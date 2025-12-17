import java.io.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

// ====================== DOMAIN ======================

enum Category {
    FOOD, RENT, UTILITIES, ENTERTAINMENT, TRANSPORT, SALARY, OTHER;

    public static Category fromString(String s) {
        try {
            return Category.valueOf(s.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return OTHER;
        }
    }
}

interface Reportable {
    String toReportString();
}

abstract class Transaction implements Reportable {
    protected String id;
    protected LocalDate date;
    protected double amount;
    protected Category category;
    protected String currency; // e.g. "INR"

    public Transaction(String id, LocalDate date, double amount,
                       Category category, String currency) {
        this.id = id;
        this.date = date;
        this.amount = amount;
        this.category = category;
        this.currency = currency;
    }

    public LocalDate getDate() { return date; }
    public double getAmount() { return amount; }
    public Category getCategory() { return category; }
    public String getCurrency() { return currency; }
    public String getId() { return id; }

    public abstract boolean isIncome();

    @Override
    public String toReportString() {
        return String.format("%s,%s,%.2f,%s,%s,%s",
                id,
                date,
                amount,
                category,
                currency,
                (isIncome() ? "INCOME" : "EXPENSE"));
    }

    @Override
    public String toString() {
        return String.format("[%s] %s | %s | %.2f %s (%s)",
                id,
                date,
                (isIncome() ? "INCOME" : "EXPENSE"),
                amount,
                currency,
                category);
    }
}

class Income extends Transaction {
    public Income(String id, LocalDate date, double amount,
                  Category category, String currency) {
        super(id, date, amount, category, currency);
    }

    @Override
    public boolean isIncome() {
        return true;
    }
}

class Expense extends Transaction {
    public Expense(String id, LocalDate date, double amount,
                   Category category, String currency) {
        super(id, date, amount, category, currency);
    }

    @Override
    public boolean isIncome() {
        return false;
    }
}

// ====================== EXCEPTIONS ======================

class OverBudgetException extends Exception {
    public OverBudgetException(String message) {
        super(message);
    }
}

class InvalidCurrencyException extends Exception {
    public InvalidCurrencyException(String message) {
        super(message);
    }
}

// ====================== STRATEGY PATTERN (Tax Rules) ======================

interface TaxStrategy {
    double applyTax(double incomeAmount);
}

class NoTaxStrategy implements TaxStrategy {
    @Override
    public double applyTax(double incomeAmount) {
        return incomeAmount;
    }
}

class FlatTaxStrategy implements TaxStrategy {
    private final double rate; // 0.1 = 10%

    public FlatTaxStrategy(double rate) {
        this.rate = rate;
    }

    @Override
    public double applyTax(double incomeAmount) {
        return incomeAmount * (1 - rate);
    }
}

// ====================== REPORT + BUILDER PATTERN ======================

class Report {
    private final int year;
    private final int month;
    private final double totalIncome;
    private final double totalExpense;
    private final double savingsRatio; // 0..1
    private final Map<Category, Double> categoryTotals;

    private Report(Builder builder) {
        this.year = builder.year;
        this.month = builder.month;
        this.totalIncome = builder.totalIncome;
        this.totalExpense = builder.totalExpense;
        this.savingsRatio = builder.savingsRatio;
        this.categoryTotals = Collections.unmodifiableMap(builder.categoryTotals);
    }

    public String toCsvLine() {
        return String.format("%d-%02d,%.2f,%.2f,%.2f",
                year, month, totalIncome, totalExpense, savingsRatio * 100);
    }

    public void printToConsole() {
        System.out.println("===== Monthly Report " + year + "-" + String.format("%02d", month) + " =====");
        System.out.printf("Total Income   : %.2f%n", totalIncome);
        System.out.printf("Total Expense  : %.2f%n", totalExpense);
        System.out.printf("Savings Ratio  : %.2f%%%n", savingsRatio * 100);
        System.out.println("Category-wise totals:");
        categoryTotals.forEach((cat, amt) ->
                System.out.printf("  %-15s : %.2f%n", cat, amt));
    }

    public static class Builder {
        private int year;
        private int month;
        private double totalIncome;
        private double totalExpense;
        private double savingsRatio;
        private Map<Category, Double> categoryTotals = new HashMap<>();

        public Builder year(int year) {
            this.year = year;
            return this;
        }

        public Builder month(int month) {
            this.month = month;
            return this;
        }

        public Builder totalIncome(double totalIncome) {
            this.totalIncome = totalIncome;
            return this;
        }

        public Builder totalExpense(double totalExpense) {
            this.totalExpense = totalExpense;
            return this;
        }

        public Builder categoryTotals(Map<Category, Double> categoryTotals) {
            this.categoryTotals = categoryTotals;
            return this;
        }

        public Builder computeSavingsRatio() {
            if (totalIncome > 0) {
                this.savingsRatio = (totalIncome - totalExpense) / totalIncome;
            } else {
                this.savingsRatio = 0.0;
            }
            return this;
        }

        public Report build() {
            return new Report(this);
        }
    }
}

// ====================== MANAGER ======================

class BudgetManager {
    private final Map<Category, Double> budgetThresholds = new HashMap<>();
    private final Map<Category, Double> spentSoFar = new HashMap<>();

    public void setBudget(Category category, double amount) {
        budgetThresholds.put(category, amount);
    }

    public void registerExpense(Expense expense) throws OverBudgetException {
        Category cat = expense.getCategory();
        double newTotal = spentSoFar.getOrDefault(cat, 0.0) + expense.getAmount();
        spentSoFar.put(cat, newTotal);

        Double limit = budgetThresholds.get(cat);
        if (limit != null && newTotal > limit) {
            throw new OverBudgetException(
                    "Budget exceeded for " + cat + "! Spent: " + newTotal + " > Limit: " + limit);
        }
    }
}

// ====================== MAIN APPLICATION ======================

public class PersonalFinanceManager {

    private static final String TRANSACTIONS_FILE = "transactions.csv";
    private static final String MONTHLY_SUMMARY_FILE = "monthly_summary.csv";
    private static final String EXPECTED_CURRENCY = "INR";

    private final List<Transaction> transactions = new ArrayList<>();
    private final Map<Category, List<Transaction>> transactionsByCategory = new HashMap<>();
    private final BudgetManager budgetManager = new BudgetManager();
    private TaxStrategy taxStrategy = new NoTaxStrategy();
    private final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    public static void main(String[] args) {
        PersonalFinanceManager app = new PersonalFinanceManager();
        app.loadSampleBudgets();
        app.loadTransactionsFromCsv();  // if file exists
        app.runCli();
    }

    private void loadSampleBudgets() {
        budgetManager.setBudget(Category.FOOD, 5000);
        budgetManager.setBudget(Category.ENTERTAINMENT, 3000);
        budgetManager.setBudget(Category.TRANSPORT, 2000);
    }

    // ------------ CLI ------------

    private void runCli() {
        Scanner sc = new Scanner(System.in);
        int choice;

        do {
            System.out.println("\n=== Personal Finance Manager ===");
            System.out.println("1. Add transaction");
            System.out.println("2. View all transactions");
            System.out.println("3. Search by category");
            System.out.println("4. Generate monthly report");
            System.out.println("5. Save monthly report to CSV");
            System.out.println("0. Exit");
            System.out.print("Enter choice: ");
            while (!sc.hasNextInt()) {
                System.out.print("Enter a number: ");
                sc.next();
            }
            choice = sc.nextInt();
            sc.nextLine(); // consume newline

            switch (choice) {
                case 1 -> addTransactionFromInput(sc);
                case 2 -> viewAllTransactions();
                case 3 -> searchByCategory(sc);
                case 4 -> generateAndShowReport(sc);
                case 5 -> generateAndSaveReport(sc);
                case 0 -> System.out.println("Goodbye!");
                default -> System.out.println("Invalid choice.");
            }

        } while (choice != 0);

        sc.close();
    }

    // ------------ Add / View / Search ------------

    private void addTransactionFromInput(Scanner sc) {
        try {
            System.out.print("Transaction type (1-Income, 2-Expense): ");
            int type = Integer.parseInt(sc.nextLine());

            System.out.print("ID: ");
            String id = sc.nextLine().trim();

            System.out.print("Date (yyyy-MM-dd): ");
            LocalDate date = LocalDate.parse(sc.nextLine().trim(), DATE_FMT);

            System.out.print("Amount: ");
            double amount = Double.parseDouble(sc.nextLine().trim());

            System.out.print("Category (FOOD, RENT, UTILITIES, ENTERTAINMENT, TRANSPORT, SALARY, OTHER): ");
            Category cat = Category.fromString(sc.nextLine());

            System.out.print("Currency (e.g., INR): ");
            String currency = sc.nextLine().trim().toUpperCase();

            if (!EXPECTED_CURRENCY.equals(currency)) {
                throw new InvalidCurrencyException("Only " + EXPECTED_CURRENCY + " is supported.");
            }

            Transaction tx;
            if (type == 1) {
                tx = new Income(id, date, amount, cat, currency);
            } else if (type == 2) {
                tx = new Expense(id, date, amount, cat, currency);
                // Budget check
                budgetManager.registerExpense((Expense) tx);
            } else {
                System.out.println("Invalid type.");
                return;
            }

            addTransaction(tx);
            System.out.println("Transaction added successfully.");

        } catch (InvalidCurrencyException | OverBudgetException e) {
            System.out.println("Error: " + e.getMessage());
        } catch (Exception e) {
            System.out.println("Invalid input: " + e.getMessage());
        }
    }

    private void addTransaction(Transaction tx) {
        transactions.add(tx);
        transactionsByCategory
                .computeIfAbsent(tx.getCategory(), c -> new ArrayList<>())
                .add(tx);
        appendTransactionToCsv(tx);
    }

    private void viewAllTransactions() {
        if (transactions.isEmpty()) {
            System.out.println("No transactions.");
            return;
        }
        transactions.forEach(System.out::println);
    }

    private void searchByCategory(Scanner sc) {
        System.out.print("Enter category: ");
        Category cat = Category.fromString(sc.nextLine());
        List<Transaction> list = transactionsByCategory.getOrDefault(cat, Collections.emptyList());
        if (list.isEmpty()) {
            System.out.println("No transactions for " + cat);
        } else {
            list.forEach(System.out::println);
        }
    }

    // ------------ Reports (Streams, Aggregations) ------------

    private Report buildMonthlyReport(int year, int month) {
        List<Transaction> monthly = transactions.stream()
                .filter(t -> t.getDate().getYear() == year &&
                             t.getDate().getMonthValue() == month)
                .collect(Collectors.toList());

        double totalIncome = monthly.stream()
                .filter(Transaction::isIncome)
                .mapToDouble(Transaction::getAmount)
                .sum();

        // Apply tax strategy to total income
        totalIncome = taxStrategy.applyTax(totalIncome);

        double totalExpense = monthly.stream()
                .filter(t -> !t.isIncome())
                .mapToDouble(Transaction::getAmount)
                .sum();

        Map<Category, Double> categoryTotals = monthly.stream()
                .collect(Collectors.groupingBy(
                        Transaction::getCategory,
                        Collectors.summingDouble(Transaction::getAmount)
                ));

        return new Report.Builder()
                .year(year)
                .month(month)
                .totalIncome(totalIncome)
                .totalExpense(totalExpense)
                .categoryTotals(categoryTotals)
                .computeSavingsRatio()
                .build();
    }

    private void generateAndShowReport(Scanner sc) {
        int[] ym = promptYearMonth(sc);
        Report report = buildMonthlyReport(ym[0], ym[1]);
        report.printToConsole();
    }

    private void generateAndSaveReport(Scanner sc) {
        int[] ym = promptYearMonth(sc);
        Report report = buildMonthlyReport(ym[0], ym[1]);
        report.printToConsole();
        saveReportToCsv(report);
    }

    private int[] promptYearMonth(Scanner sc) {
        System.out.print("Enter year (e.g., 2025): ");
        int year = Integer.parseInt(sc.nextLine().trim());
        System.out.print("Enter month (1-12): ");
        int month = Integer.parseInt(sc.nextLine().trim());
        return new int[]{year, month};
    }

    // ------------ CSV I/O ------------

    private void loadTransactionsFromCsv() {
        Path path = Paths.get(TRANSACTIONS_FILE);
        if (!Files.exists(path)) return;

        try (BufferedReader br = Files.newBufferedReader(path)) {
            String line;
            while ((line = br.readLine()) != null) {
                // id,date,amount,category,currency,type
                String[] parts = line.split(",");
                if (parts.length < 6) continue;

                String id = parts[0].trim();
                LocalDate date = LocalDate.parse(parts[1].trim());
                double amount = Double.parseDouble(parts[2].trim());
                Category cat = Category.fromString(parts[3].trim());
                String currency = parts[4].trim().toUpperCase();
                String type = parts[5].trim().toUpperCase();

                if (!EXPECTED_CURRENCY.equals(currency)) {
                    System.out.println("Skipping transaction " + id + " due to invalid currency: " + currency);
                    continue;
                }

                Transaction tx;
                if (type.equals("INCOME")) {
                    tx = new Income(id, date, amount, cat, currency);
                } else {
                    tx = new Expense(id, date, amount, cat, currency);
                }
                transactions.add(tx);
                transactionsByCategory
                        .computeIfAbsent(cat, c -> new ArrayList<>())
                        .add(tx);
            }
        } catch (IOException e) {
            System.out.println("Error reading transactions file: " + e.getMessage());
        }
    }

    private void appendTransactionToCsv(Transaction tx) {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(TRANSACTIONS_FILE, true))) {
            bw.write(tx.toReportString());
            bw.newLine();
        } catch (IOException e) {
            System.out.println("Error writing transaction to file: " + e.getMessage());
        }
    }

    private void saveReportToCsv(Report report) {
        // Append a simple line: yyyy-mm,totalIncome,totalExpense,savings%
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(MONTHLY_SUMMARY_FILE, true))) {
            bw.write(report.toCsvLine());
            bw.newLine();
            System.out.println("Report saved to " + MONTHLY_SUMMARY_FILE);
        } catch (IOException e) {
            System.out.println("Error writing report: " + e.getMessage());
        }
    }
}

