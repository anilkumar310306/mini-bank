import java.util.ArrayList;
import java.util.Scanner;

public class Customer {
    private int customerId;
    private String name;
    private String email;
    private String phone;

    public Customer(int customerId, String name, String email, String phone) {
        this.customerId = customerId;
        this.name = name;
        this.email = email;
        this.phone = phone;
    }

    public int getCustomerId() { return customerId; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }

    public void displayCustomer() {
        System.out.println("ID: " + customerId + " | Name: " + name + " | Email: " + email + " | Phone: " + phone);
    }

    public static void main(String[] args) {
        Scanner sc = new Scanner(System.in);
        ArrayList<Customer> customerList = new ArrayList<>();
        int nextId = 101;

        System.out.println("=== Customer Registration ===");

        while (true) {
    System.out.print("\nEnter Name (or press Enter to finish): ");
    String name = sc.nextLine();

    if (name.isEmpty()) {
        break; // Exits the loop cleanly when Name is left blank
    }

    System.out.print("Enter Email: ");
    String email = sc.nextLine();

    System.out.print("Enter Phone: ");
    String phone = sc.nextLine();

    Customer c = new Customer(nextId++, name, email, phone);
    customerList.add(c);
    System.out.println("Saved! Customer ID: " + c.getCustomerId());
}

        System.out.println("\n=== Registered Customers ===");
        for (Customer c : customerList) {
            c.displayCustomer();
        }

        sc.close();
    }
}