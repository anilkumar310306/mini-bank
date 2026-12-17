import java.util.ArrayList;
import java.util.Scanner;

public class Transaction {
    
    private int transactionId;
    private int accountNumber;
    private String type; 
    private double amount;

    public Transaction(int transactionId, int accountNumber, String type, double amount) {
        this.transactionId = transactionId;
        this.accountNumber = accountNumber;
        this.type = type;
        this.amount = amount;
    }
    public int getTransactionId() { return transactionId; }
    public int getAccountNumber() { return accountNumber; }
    public String getType() { return type; }
    public double getAmount() { return amount; }
    public void displayTransaction() {
        System.out.println(
            "Txn ID: " + transactionId +
            " | Acc No: " + accountNumber +
            " | Type: " + type +
            " | Amount: Rs." + amount
        );
    }
    public static void main(String[] args) {
        Scanner sc = new Scanner(System.in);
        ArrayList<Transaction> txnList = new ArrayList<>();
        int nextTxnId = 5001;

        System.out.println("=== Record Bank Transaction ===");

        while (true) {
            System.out.print("\nEnter Account Number (or press Enter to finish): ");
            String input = sc.nextLine();

            if (input.isEmpty()) {
                break; 
            }

            int accountNumber = Integer.parseInt(input);

            System.out.print("Type (DEPOSIT / WITHDRAWAL): ");
            String type = sc.nextLine().toUpperCase();

            System.out.print("Enter Amount: ");
            double amount = Double.parseDouble(sc.nextLine());

            Transaction txn = new Transaction(nextTxnId++, accountNumber, type, amount);
            txnList.add(txn);
            System.out.println("Recorded! Transaction ID: " + txn.getTransactionId());
        }

        System.out.println("\n=== Passbook History (" + txnList.size() + ") ===");
        for (Transaction t : txnList) {
            t.displayTransaction();
        }

        sc.close();
    }
}