import java.util.ArrayList;
import java.util.Scanner;

public class Account {
    // 1. Data fields (every account has these 4 things)
    private int accountNumber;
    private int customerId;
    private String pin;
    private double balance;

    // 2. Constructor (creates a new account)
    public Account(int accountNumber, int customerId, String pin, double balance) {
        this.accountNumber = accountNumber;
        this.customerId = customerId;
        this.pin = pin;
        this.balance = balance;
    }

    // 3. Getters & Setter (read details or update balance)
    public int getAccountNumber() { return accountNumber; }
    public int getCustomerId() { return customerId; }
    public String getPin() { return pin; }
    public double getBalance() { return balance; }

    public void setBalance(double balance) { this.balance = balance; }

    // 4. Print one account's details
    public void displayAccount() {
        System.out.println(
            "Acc No: " + accountNumber +
            " | Customer ID: " + customerId +
            " | Balance: Rs." + balance
        );
    }

    // 5. Main method to test creating accounts
    public static void main(String[] args) {
        Scanner sc = new Scanner(System.in);
        ArrayList<Account> accountList = new ArrayList<>();
        int nextAccNo = 1001;

        System.out.println("=== Create Bank Account ===");

        while (true) {
            System.out.print("\nEnter Customer ID (or press Enter to finish): ");
            String input = sc.nextLine();

            if (input.isEmpty()) {
                break; // Stop when left blank
            }

            int customerId = Integer.parseInt(input); // Convert text to int

            System.out.print("Set 4-digit PIN: ");
            String pin = sc.nextLine();

            System.out.print("Enter Opening Balance: ");
            double balance = Double.parseDouble(sc.nextLine()); // Convert text to double

            Account acc = new Account(nextAccNo++, customerId, pin, balance);
            accountList.add(acc);
            System.out.println("Saved! Account Number: " + acc.getAccountNumber());
        }

        System.out.println("\n=== All Created Accounts (" + accountList.size() + ") ===");
        for (Account a : accountList) {
            a.displayAccount();
        }

        sc.close();
    }
}