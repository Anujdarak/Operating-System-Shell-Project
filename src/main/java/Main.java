import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");

            String input = sc.nextLine();

            if (input.equals("exit 0")) {
                System.exit(0);
            } else {
                System.out.println(input + ": command not found");
            }
        }
    }
}
