import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Scanner;

public class BankService {

    // 1. Save a new customer in MySQL
    public Customer createCustomer(String name, String email, String phone) {
        String sql = "INSERT INTO customers (name, email, phone) VALUES (?, ?, ?)";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, name);
            ps.setString(2, email);
            ps.setString(3, phone);
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return new Customer(keys.getInt(1), name, email, phone);
                }
            }
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) {
                System.out.println("Error: That email is already registered.");
            } else {
                System.out.println("Database error: " + e.getMessage());
            }
        }
        return null;
    }

    // 2. Open a new bank account in MySQL
    public Account createAccount(int customerId, String pin, double openingBalance) {
        if (openingBalance < 0) {
            System.out.println("Opening balance cannot be negative.");
            return null;
        }

        String sql = "INSERT INTO accounts (customer_id, pin, balance) VALUES (?, ?, ?)";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setInt(1, customerId);
            ps.setString(2, pin);
            ps.setDouble(3, openingBalance);
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return new Account(keys.getInt(1), customerId, pin, openingBalance);
                }
            }
        } catch (SQLException e) {
            if (e.getErrorCode() == 1452) {
                System.out.println("Error: Customer ID " + customerId + " does not exist.");
            } else {
                System.out.println("Database error: " + e.getMessage());
            }
        }
        return null;
    }

    // 3. Look up one account from MySQL
    public Account findAccount(int accNo) {
        String sql = "SELECT account_number, customer_id, pin, balance FROM accounts WHERE account_number = ?";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, accNo);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new Account(
                        rs.getInt("account_number"),
                        rs.getInt("customer_id"),
                        rs.getString("pin"),
                        rs.getDouble("balance")
                    );
                }
            }
        } catch (SQLException e) {
            System.out.println("Database error: " + e.getMessage());
        }
        return null;
    }

    // 4. Deposit money (balance update + passbook entry in one transaction)
    public void deposit(int accNo, double amount) {
        if (amount <= 0) {
            System.out.println("Amount must be greater than 0.");
            return;
        }

        String updateSql = "UPDATE accounts SET balance = balance + ? WHERE account_number = ?";

        try (Connection conn = DBConnection.getConnection()) {
            conn.setAutoCommit(false);

            try {
                try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                    ps.setDouble(1, amount);
                    ps.setInt(2, accNo);

                    if (ps.executeUpdate() == 0) {
                        conn.rollback();
                        System.out.println("Account not found.");
                        return;
                    }
                }

                recordTransaction(conn, accNo, "DEPOSIT", amount);
                double newBalance = getBalance(conn, accNo);

                conn.commit();
                System.out.println("Deposited Rs." + amount + " | New Balance: Rs." + newBalance);

            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            System.out.println("Database error: " + e.getMessage());
        }
    }

    // 5. Withdraw money (locks row, verifies PIN & balance, logs transaction)
    public void withdraw(int accNo, String pin, double amount) {
        if (amount <= 0) {
            System.out.println("Amount must be greater than 0.");
            return;
        }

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
                            System.out.println("Account not found.");
                            return;
                        }
                        dbPin = rs.getString("pin");
                        balance = rs.getDouble("balance");
                    }
                }

                if (!dbPin.equals(pin)) {
                    conn.rollback();
                    System.out.println("Incorrect PIN.");
                    return;
                }
                if (balance < amount) {
                    conn.rollback();
                    System.out.println("Insufficient balance.");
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
                System.out.println("Withdrawn Rs." + amount + " | New Balance: Rs." + newBalance);

            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            System.out.println("Database error: " + e.getMessage());
        }
    }

    // 6. Transfer money (all-or-nothing across both accounts and both logs)
    public void transfer(int fromAccNo, int toAccNo, String pin, double amount) {
        if (fromAccNo == toAccNo) {
            System.out.println("Cannot transfer to the same account.");
            return;
        }
        if (amount <= 0) {
            System.out.println("Amount must be greater than 0.");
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
                    ps.setInt(1, fromAccNo);

                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            conn.rollback();
                            System.out.println("Sender account not found.");
                            return;
                        }
                        senderPin = rs.getString("pin");
                        senderBalance = rs.getDouble("balance");
                    }
                }

                if (!senderPin.equals(pin)) {
                    conn.rollback();
                    System.out.println("Incorrect PIN.");
                    return;
                }
                if (senderBalance < amount) {
                    conn.rollback();
                    System.out.println("Insufficient balance for transfer.");
                    return;
                }

                try (PreparedStatement ps = conn.prepareStatement(receiverCheckSql)) {
                    ps.setInt(1, toAccNo);

                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            conn.rollback();
                            System.out.println("Receiver account not found.");
                            return;
                        }
                    }
                }

                try (PreparedStatement ps = conn.prepareStatement(debitSql)) {
                    ps.setDouble(1, amount);
                    ps.setInt(2, fromAccNo);
                    ps.executeUpdate();
                }

                try (PreparedStatement ps = conn.prepareStatement(creditSql)) {
                    ps.setDouble(1, amount);
                    ps.setInt(2, toAccNo);
                    ps.executeUpdate();
                }

                recordTransaction(conn, fromAccNo, "TRANSFER_OUT", amount);
                recordTransaction(conn, toAccNo, "TRANSFER_IN", amount);

                conn.commit();
                System.out.println("Transferred Rs." + amount + " from " + fromAccNo + " to " + toAccNo);

            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            System.out.println("Database error: " + e.getMessage());
        }
    }

    // 7. Show account passbook with MySQL timestamps
    public void showPassbook(int accNo) {
        Account acc = findAccount(accNo);
        if (acc == null) {
            System.out.println("Account not found.");
            return;
        }

        String sql = "SELECT transaction_id, account_number, type, amount, created_at "
                   + "FROM transactions WHERE account_number = ? ORDER BY transaction_id ASC";

        System.out.println("\n=== Passbook for Account " + accNo + " (Balance: Rs." + acc.getBalance() + ") ===");

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, accNo);

            try (ResultSet rs = ps.executeQuery()) {
                boolean hasRows = false;

                while (rs.next()) {
                    hasRows = true;
                    Transaction t = new Transaction(
                        rs.getInt("transaction_id"),
                        rs.getInt("account_number"),
                        rs.getString("type"),
                        rs.getDouble("amount")
                    );
                    System.out.print("[" + rs.getTimestamp("created_at") + "] ");
                    t.displayTransaction();
                }

                if (!hasRows) {
                    System.out.println("No transactions yet.");
                }
            }
        } catch (SQLException e) {
            System.out.println("Database error: " + e.getMessage());
        }
    }

    // Shared helper: inserts a passbook row using the caller's active transaction
    private void recordTransaction(Connection conn, int accNo, String type, double amount) throws SQLException {
        String sql = "INSERT INTO transactions (account_number, type, amount) VALUES (?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, accNo);
            ps.setString(2, type);
            ps.setDouble(3, amount);
            ps.executeUpdate();
        }
    }

    // Shared helper: reads the latest balance inside the active transaction
    private double getBalance(Connection conn, int accNo) throws SQLException {
        String sql = "SELECT balance FROM accounts WHERE account_number = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, accNo);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getDouble("balance");
                }
            }
        }
        throw new SQLException("Could not fetch balance for account " + accNo);
    }

    // Full CLI menu
    public static void main(String[] args) {
        Scanner sc = new Scanner(System.in);
        BankService bank = new BankService();

        System.out.println("=== Bank Service (MySQL Connected) ===");

        while (true) {
            System.out.print("\nAction (customer / account / find / deposit / withdraw / transfer / passbook, or Enter to stop): ");
            String action = sc.nextLine().trim().toLowerCase();

            if (action.isEmpty()) {
                break;
            }

            try {
                if (action.equals("customer")) {
                    System.out.print("Name: ");
                    String name = sc.nextLine().trim();
                    System.out.print("Email: ");
                    String email = sc.nextLine().trim();
                    System.out.print("Phone: ");
                    String phone = sc.nextLine().trim();

                    Customer c = bank.createCustomer(name, email, phone);
                    if (c != null) {
                        System.out.println("Saved to MySQL!");
                        c.displayCustomer();
                    }

                } else if (action.equals("account")) {
                    System.out.print("Customer ID: ");
                    int customerId = Integer.parseInt(sc.nextLine().trim());
                    System.out.print("Set 4-digit PIN: ");
                    String pin = sc.nextLine().trim();
                    System.out.print("Opening Balance: ");
                    double balance = Double.parseDouble(sc.nextLine().trim());

                    Account acc = bank.createAccount(customerId, pin, balance);
                    if (acc != null) {
                        System.out.println("Saved to MySQL!");
                        acc.displayAccount();
                    }

                } else if (action.equals("find")) {
                    System.out.print("Account No: ");
                    int accNo = Integer.parseInt(sc.nextLine().trim());

                    Account acc = bank.findAccount(accNo);
                    if (acc != null) {
                        acc.displayAccount();
                    } else {
                        System.out.println("Account not found.");
                    }

                } else if (action.equals("deposit")) {
                    System.out.print("Account No: ");
                    int accNo = Integer.parseInt(sc.nextLine().trim());
                    System.out.print("Amount: ");
                    double amt = Double.parseDouble(sc.nextLine().trim());
                    bank.deposit(accNo, amt);

                } else if (action.equals("withdraw")) {
                    System.out.print("Account No: ");
                    int accNo = Integer.parseInt(sc.nextLine().trim());
                    System.out.print("PIN: ");
                    String pin = sc.nextLine().trim();
                    System.out.print("Amount: ");
                    double amt = Double.parseDouble(sc.nextLine().trim());
                    bank.withdraw(accNo, pin, amt);

                } else if (action.equals("transfer")) {
                    System.out.print("From Account No: ");
                    int from = Integer.parseInt(sc.nextLine().trim());
                    System.out.print("To Account No: ");
                    int to = Integer.parseInt(sc.nextLine().trim());
                    System.out.print("Sender PIN: ");
                    String pin = sc.nextLine().trim();
                    System.out.print("Amount: ");
                    double amt = Double.parseDouble(sc.nextLine().trim());
                    bank.transfer(from, to, pin, amt);

                } else if (action.equals("passbook")) {
                    System.out.print("Account No: ");
                    int accNo = Integer.parseInt(sc.nextLine().trim());
                    bank.showPassbook(accNo);

                } else {
                    System.out.println("Unknown action. Try: customer, account, find, deposit, withdraw, transfer, or passbook.");
                }
            } catch (NumberFormatException e) {
                System.out.println("Invalid number entered. Please try again.");
            }
        }

        sc.close();
    }
}