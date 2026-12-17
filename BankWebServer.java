import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class BankWebServer {
    private static final int PORT = 8080;

    public static void main(String[] args) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);

        // API endpoints (connected directly to MySQL bank_db)
        server.createContext("/api/customers", BankWebServer::handleGetCustomers);
        server.createContext("/api/accounts", BankWebServer::handleGetAccounts);
        server.createContext("/api/find", BankWebServer::handleFindAccount);
        server.createContext("/api/customer", BankWebServer::handleCreateCustomer);
        server.createContext("/api/account", BankWebServer::handleCreateAccount);
        server.createContext("/api/deposit", BankWebServer::handleDeposit);
        server.createContext("/api/withdraw", BankWebServer::handleWithdraw);
        server.createContext("/api/transfer", BankWebServer::handleTransfer);
        server.createContext("/api/passbook", BankWebServer::handlePassbook);

        // Static frontend files (from ./web)
        server.createContext("/", BankWebServer::handleStatic);

        server.setExecutor(null);
        server.start();
        System.out.println("Mini Bank Web Server running at http://localhost:" + PORT);
        System.out.println("Keep this terminal open. Press Ctrl+C to stop.");
    }

    // ---------- Static File Handler ----------

    private static void handleStatic(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"ok\":false,\"message\":\"Method not allowed.\"}");
            return;
        }

        String reqPath = exchange.getRequestURI().getPath();
        String fileName;
        String contentType;

        if ("/".equals(reqPath) || "/index.html".equals(reqPath)) {
            fileName = "index.html";
            contentType = "text/html; charset=UTF-8";
        } else if ("/style.css".equals(reqPath)) {
            fileName = "style.css";
            contentType = "text/css; charset=UTF-8";
        } else if ("/app.js".equals(reqPath)) {
            fileName = "app.js";
            contentType = "application/javascript; charset=UTF-8";
        } else if ("/favicon.ico".equals(reqPath)) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        } else {
            sendJson(exchange, 404, "{\"ok\":false,\"message\":\"Page not found.\"}");
            return;
        }

        Path path = Paths.get("web", fileName);
        if (!Files.exists(path)) {
            sendJson(exchange, 404, "{\"ok\":false,\"message\":\"Missing file: " + escapeJson(path.toString()) + "\"}");
            return;
        }

        byte[] bytes = Files.readAllBytes(path);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    // ---------- API Handlers ----------

    private static void handleGetCustomers(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) return;

        String sql = "SELECT customer_id, name, email, phone FROM customers ORDER BY customer_id ASC";
        StringBuilder sb = new StringBuilder("{\"ok\":true,\"customers\":[");

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            boolean first = true;
            while (rs.next()) {
                if (!first) sb.append(",");
                first = false;
                sb.append("{\"customerId\":").append(rs.getInt("customer_id"))
                  .append(",\"name\":\"").append(escapeJson(rs.getString("name")))
                  .append("\",\"email\":\"").append(escapeJson(rs.getString("email")))
                  .append("\",\"phone\":\"").append(escapeJson(rs.getString("phone")))
                  .append("\"}");
            }
            sb.append("]}");
            sendJson(exchange, 200, sb.toString());
        } catch (SQLException e) {
            sendJson(exchange, 500, errorJson("Database error: " + e.getMessage()));
        }
    }

    private static void handleGetAccounts(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) return;

        String sql = "SELECT a.account_number, a.customer_id, c.name, a.balance "
                   + "FROM accounts a JOIN customers c ON a.customer_id = c.customer_id "
                   + "ORDER BY a.account_number ASC";
        StringBuilder sb = new StringBuilder("{\"ok\":true,\"accounts\":[");

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            boolean first = true;
            while (rs.next()) {
                if (!first) sb.append(",");
                first = false;
                sb.append("{\"accountNumber\":").append(rs.getInt("account_number"))
                  .append(",\"customerId\":").append(rs.getInt("customer_id"))
                  .append(",\"customerName\":\"").append(escapeJson(rs.getString("name")))
                  .append("\",\"balance\":").append(fmt(rs.getDouble("balance")))
                  .append("}");
            }
            sb.append("]}");
            sendJson(exchange, 200, sb.toString());
        } catch (SQLException e) {
            sendJson(exchange, 500, errorJson("Database error: " + e.getMessage()));
        }
    }

    private static void handleFindAccount(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) return;

        try {
            Map<String, String> params = parseFormData(exchange.getRequestURI().getRawQuery());
            int accNo = parsePositiveInt(params.get("accNo"), "Account number");

            String sql = "SELECT a.account_number, a.customer_id, c.name, a.balance "
                       + "FROM accounts a JOIN customers c ON a.customer_id = c.customer_id "
                       + "WHERE a.account_number = ?";

            try (Connection conn = DBConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {

                ps.setInt(1, accNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        sendJson(exchange, 404, errorJson("Account " + accNo + " not found."));
                        return;
                    }
                    String json = "{\"ok\":true,\"account\":{"
                        + "\"accountNumber\":" + rs.getInt("account_number")
                        + ",\"customerId\":" + rs.getInt("customer_id")
                        + ",\"customerName\":\"" + escapeJson(rs.getString("name")) + "\""
                        + ",\"balance\":" + fmt(rs.getDouble("balance"))
                        + "}}";
                    sendJson(exchange, 200, json);
                }
            }
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, errorJson(e.getMessage()));
        } catch (SQLException e) {
            sendJson(exchange, 500, errorJson("Database error: " + e.getMessage()));
        }
    }

    private static void handleCreateCustomer(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST")) return;

        Map<String, String> params = parseFormData(readBody(exchange));
        String name = params.getOrDefault("name", "");
        String email = params.getOrDefault("email", "");
        String phone = params.getOrDefault("phone", "");

        if (name.isEmpty() || email.isEmpty() || phone.isEmpty()) {
            sendJson(exchange, 400, errorJson("Name, email, and phone are all required."));
            return;
        }

        String sql = "INSERT INTO customers (name, email, phone) VALUES (?, ?, ?)";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, name);
            ps.setString(2, email);
            ps.setString(3, phone);
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    int id = keys.getInt(1);
                    String json = "{\"ok\":true,\"message\":\"Customer created! ID: " + id + "\""
                        + ",\"customer\":{\"customerId\":" + id
                        + ",\"name\":\"" + escapeJson(name) + "\""
                        + ",\"email\":\"" + escapeJson(email) + "\""
                        + ",\"phone\":\"" + escapeJson(phone) + "\"}}";
                    sendJson(exchange, 201, json);
                    return;
                }
            }
            sendJson(exchange, 500, errorJson("Could not read generated customer ID."));
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) {
                sendJson(exchange, 400, errorJson("That email is already registered."));
            } else {
                sendJson(exchange, 500, errorJson("Database error: " + e.getMessage()));
            }
        }
    }

    private static void handleCreateAccount(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST")) return;

        try {
            Map<String, String> params = parseFormData(readBody(exchange));
            int customerId = parsePositiveInt(params.get("customerId"), "Customer ID");
            String pin = params.getOrDefault("pin", "");
            double balance = parseAmount(params.get("balance"), "Opening balance", true);

            if (!pin.matches("\\d{4}")) {
                sendJson(exchange, 400, errorJson("PIN must be exactly 4 digits."));
                return;
            }

            String sql = "INSERT INTO accounts (customer_id, pin, balance) VALUES (?, ?, ?)";

            try (Connection conn = DBConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

                ps.setInt(1, customerId);
                ps.setString(2, pin);
                ps.setDouble(3, balance);
                ps.executeUpdate();

                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        int accNo = keys.getInt(1);
                        String json = "{\"ok\":true,\"message\":\"Account created! Account No: " + accNo + "\""
                            + ",\"account\":{\"accountNumber\":" + accNo
                            + ",\"customerId\":" + customerId
                            + ",\"balance\":" + fmt(balance) + "}}";
                        sendJson(exchange, 201, json);
                        return;
                    }
                }
                sendJson(exchange, 500, errorJson("Could not read generated account number."));
            }
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, errorJson(e.getMessage()));
        } catch (SQLException e) {
            if (e.getErrorCode() == 1452) {
                sendJson(exchange, 400, errorJson("That Customer ID does not exist."));
            } else {
                sendJson(exchange, 500, errorJson("Database error: " + e.getMessage()));
            }
        }
    }

    private static void handleDeposit(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST")) return;

        try {
            Map<String, String> params = parseFormData(readBody(exchange));
            int accNo = parsePositiveInt(params.get("accNo"), "Account number");
            double amount = parseAmount(params.get("amount"), "Amount", false);

            String updateSql = "UPDATE accounts SET balance = balance + ? WHERE account_number = ?";

            try (Connection conn = DBConnection.getConnection()) {
                conn.setAutoCommit(false);
                try {
                    try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                        ps.setDouble(1, amount);
                        ps.setInt(2, accNo);
                        if (ps.executeUpdate() == 0) {
                            conn.rollback();
                            sendJson(exchange, 404, errorJson("Account " + accNo + " not found."));
                            return;
                        }
                    }

                    recordTransaction(conn, accNo, "DEPOSIT", amount);
                    double newBalance = getBalance(conn, accNo);
                    conn.commit();

                    sendJson(exchange, 200, "{\"ok\":true,\"message\":\"Deposited Rs." + fmt(amount)
                        + " into account " + accNo + ". New balance: Rs." + fmt(newBalance)
                        + "\",\"balance\":" + fmt(newBalance) + "}");
                } catch (SQLException e) {
                    conn.rollback();
                    throw e;
                }
            }
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, errorJson(e.getMessage()));
        } catch (SQLException e) {
            sendJson(exchange, 500, errorJson("Database error: " + e.getMessage()));
        }
    }

    private static void handleWithdraw(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST")) return;

        try {
            Map<String, String> params = parseFormData(readBody(exchange));
            int accNo = parsePositiveInt(params.get("accNo"), "Account number");
            String pin = params.getOrDefault("pin", "");
            double amount = parseAmount(params.get("amount"), "Amount", false);

            String checkSql = "SELECT pin, balance FROM accounts WHERE account_number = ? FOR UPDATE";
            String updateSql = "UPDATE accounts SET balance = balance - ? WHERE account_number = ?";

            try (Connection conn = DBConnection.getConnection()) {
                conn.setAutoCommit(false);
                try {
                    String dbPin;
                    double balance;

                    try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                        ps.setInt(1, accNo);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                conn.rollback();
                                sendJson(exchange, 404, errorJson("Account " + accNo + " not found."));
                                return;
                            }
                            dbPin = rs.getString("pin");
                            balance = rs.getDouble("balance");
                        }
                    }

                    if (!dbPin.equals(pin)) {
                        conn.rollback();
                        sendJson(exchange, 401, errorJson("Incorrect PIN."));
                        return;
                    }
                    if (balance < amount) {
                        conn.rollback();
                        sendJson(exchange, 400, errorJson("Insufficient balance (available: Rs." + fmt(balance) + ")."));
                        return;
                    }

                    try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                        ps.setDouble(1, amount);
                        ps.setInt(2, accNo);
                        ps.executeUpdate();
                    }

                    recordTransaction(conn, accNo, "WITHDRAWAL", amount);
                    double newBalance = getBalance(conn, accNo);
                    conn.commit();

                    sendJson(exchange, 200, "{\"ok\":true,\"message\":\"Withdrew Rs." + fmt(amount)
                        + " from account " + accNo + ". New balance: Rs." + fmt(newBalance)
                        + "\",\"balance\":" + fmt(newBalance) + "}");
                } catch (SQLException e) {
                    conn.rollback();
                    throw e;
                }
            }
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, errorJson(e.getMessage()));
        } catch (SQLException e) {
            sendJson(exchange, 500, errorJson("Database error: " + e.getMessage()));
        }
    }

    private static void handleTransfer(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "POST")) return;

        try {
            Map<String, String> params = parseFormData(readBody(exchange));
            int fromAcc = parsePositiveInt(params.get("fromAccNo"), "Sender account number");
            int toAcc = parsePositiveInt(params.get("toAccNo"), "Receiver account number");
            String pin = params.getOrDefault("pin", "");
            double amount = parseAmount(params.get("amount"), "Amount", false);

            if (fromAcc == toAcc) {
                sendJson(exchange, 400, errorJson("Cannot transfer to the same account."));
                return;
            }

            String senderCheckSql = "SELECT pin, balance FROM accounts WHERE account_number = ? FOR UPDATE";
            String receiverCheckSql = "SELECT account_number FROM accounts WHERE account_number = ? FOR UPDATE";
            String debitSql = "UPDATE accounts SET balance = balance - ? WHERE account_number = ?";
            String creditSql = "UPDATE accounts SET balance = balance + ? WHERE account_number = ?";

            try (Connection conn = DBConnection.getConnection()) {
                conn.setAutoCommit(false);
                try {
                    String senderPin;
                    double senderBalance;

                    try (PreparedStatement ps = conn.prepareStatement(senderCheckSql)) {
                        ps.setInt(1, fromAcc);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                conn.rollback();
                                sendJson(exchange, 404, errorJson("Sender account " + fromAcc + " not found."));
                                return;
                            }
                            senderPin = rs.getString("pin");
                            senderBalance = rs.getDouble("balance");
                        }
                    }

                    if (!senderPin.equals(pin)) {
                        conn.rollback();
                        sendJson(exchange, 401, errorJson("Incorrect sender PIN."));
                        return;
                    }
                    if (senderBalance < amount) {
                        conn.rollback();
                        sendJson(exchange, 400, errorJson("Insufficient balance (available: Rs." + fmt(senderBalance) + ")."));
                        return;
                    }

                    try (PreparedStatement ps = conn.prepareStatement(receiverCheckSql)) {
                        ps.setInt(1, toAcc);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                conn.rollback();
                                sendJson(exchange, 404, errorJson("Receiver account " + toAcc + " not found."));
                                return;
                            }
                        }
                    }

                    try (PreparedStatement ps = conn.prepareStatement(debitSql)) {
                        ps.setDouble(1, amount);
                        ps.setInt(2, fromAcc);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement(creditSql)) {
                        ps.setDouble(1, amount);
                        ps.setInt(2, toAcc);
                        ps.executeUpdate();
                    }

                    recordTransaction(conn, fromAcc, "TRANSFER_OUT", amount);
                    recordTransaction(conn, toAcc, "TRANSFER_IN", amount);
                    conn.commit();

                    sendJson(exchange, 200, "{\"ok\":true,\"message\":\"Transferred Rs." + fmt(amount)
                        + " from " + fromAcc + " to " + toAcc + ".\"}");
                } catch (SQLException e) {
                    conn.rollback();
                    throw e;
                }
            }
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, errorJson(e.getMessage()));
        } catch (SQLException e) {
            sendJson(exchange, 500, errorJson("Database error: " + e.getMessage()));
        }
    }

    private static void handlePassbook(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) return;

        try {
            Map<String, String> params = parseFormData(exchange.getRequestURI().getRawQuery());
            int accNo = parsePositiveInt(params.get("accNo"), "Account number");

            String accSql = "SELECT a.account_number, c.name, a.balance "
                          + "FROM accounts a JOIN customers c ON a.customer_id = c.customer_id "
                          + "WHERE a.account_number = ?";
            String txnSql = "SELECT transaction_id, type, amount, created_at "
                          + "FROM transactions WHERE account_number = ? ORDER BY transaction_id DESC";

            try (Connection conn = DBConnection.getConnection()) {
                StringBuilder sb = new StringBuilder();

                try (PreparedStatement ps = conn.prepareStatement(accSql)) {
                    ps.setInt(1, accNo);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            sendJson(exchange, 404, errorJson("Account " + accNo + " not found."));
                            return;
                        }
                        sb.append("{\"ok\":true,\"account\":{")
                          .append("\"accountNumber\":").append(rs.getInt("account_number"))
                          .append(",\"customerName\":\"").append(escapeJson(rs.getString("name")))
                          .append("\",\"balance\":").append(fmt(rs.getDouble("balance")))
                          .append("},\"transactions\":[");
                    }
                }

                try (PreparedStatement ps = conn.prepareStatement(txnSql)) {
                    ps.setInt(1, accNo);
                    try (ResultSet rs = ps.executeQuery()) {
                        boolean first = true;
                        while (rs.next()) {
                            if (!first) sb.append(",");
                            first = false;
                            Timestamp ts = rs.getTimestamp("created_at");
                            String tsText = (ts == null) ? "" : ts.toString().replaceFirst("\\.0+$", "");
                            sb.append("{\"transactionId\":").append(rs.getInt("transaction_id"))
                              .append(",\"type\":\"").append(escapeJson(rs.getString("type")))
                              .append("\",\"amount\":").append(fmt(rs.getDouble("amount")))
                              .append(",\"createdAt\":\"").append(escapeJson(tsText))
                              .append("\"}");
                        }
                    }
                }

                sb.append("]}");
                sendJson(exchange, 200, sb.toString());
            }
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, errorJson(e.getMessage()));
        } catch (SQLException e) {
            sendJson(exchange, 500, errorJson("Database error: " + e.getMessage()));
        }
    }

    // ---------- Shared Helpers ----------

    private static void recordTransaction(Connection conn, int accNo, String type, double amount) throws SQLException {
        String sql = "INSERT INTO transactions (account_number, type, amount) VALUES (?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, accNo);
            ps.setString(2, type);
            ps.setDouble(3, amount);
            ps.executeUpdate();
        }
    }

    private static double getBalance(Connection conn, int accNo) throws SQLException {
        String sql = "SELECT balance FROM accounts WHERE account_number = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, accNo);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getDouble("balance");
                }
            }
        }
        throw new SQLException("Could not read balance for account " + accNo);
    }

    private static boolean requireMethod(HttpExchange exchange, String expected) throws IOException {
        if (!expected.equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, errorJson("Method not allowed."));
            return false;
        }
        return true;
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int len;
            while ((len = is.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static Map<String, String> parseFormData(String raw) throws IOException {
        Map<String, String> map = new HashMap<>();
        if (raw == null || raw.trim().isEmpty()) {
            return map;
        }
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) continue;
            String[] parts = pair.split("=", 2);
            String key = URLDecoder.decode(parts[0], "UTF-8");
            String value = parts.length > 1 ? URLDecoder.decode(parts[1], "UTF-8") : "";
            map.put(key, value.trim());
        }
        return map;
    }

    private static int parsePositiveInt(String raw, String label) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException(label + " is required.");
        }
        try {
            int val = Integer.parseInt(raw.trim());
            if (val <= 0) {
                throw new IllegalArgumentException(label + " must be greater than 0.");
            }
            return val;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " must be a valid whole number.");
        }
    }

    private static double parseAmount(String raw, String label, boolean allowZero) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException(label + " is required.");
        }
        try {
            double val = Double.parseDouble(raw.trim());
            if (!Double.isFinite(val)) {
                throw new IllegalArgumentException(label + " must be a valid number.");
            }
            if (allowZero ? val < 0 : val <= 0) {
                throw new IllegalArgumentException(allowZero
                    ? label + " cannot be negative."
                    : label + " must be greater than 0.");
            }
            return val;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " must be a valid number.");
        }
    }

    private static String fmt(double amount) {
        return String.format(Locale.US, "%.2f", amount);
    }

    private static String errorJson(String msg) {
        return "{\"ok\":false,\"message\":\"" + escapeJson(msg) + "\"}";
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '"':  sb.append("\\\""); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}