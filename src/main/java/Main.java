import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);
        String currentDirectory = System.getProperty("user.dir");

        while (true) {
            System.out.print("$ ");

            String input = sc.nextLine();

            if (input.equals("exit")) {
                System.exit(0);
            }

            else if (input.startsWith("echo ")) {
                List<String> parts = parse(input);
                // echo prints everything after command as-is joined by space rules already handled
                System.out.println(String.join(" ", parts.subList(1, parts.size())));
            }

            else if (input.equals("pwd")) {
                System.out.println(currentDirectory);
            }

            else if (input.startsWith("cd ")) {
                String path = input.substring(3).trim();

                if (path.equals("~")) {
                    String home = System.getenv("HOME");
                    if (home != null) {
                        currentDirectory = home;
                    }
                    continue;
                }

                File dir;

                if (new File(path).isAbsolute()) {
                    dir = new File(path);
                } else {
                    dir = new File(currentDirectory, path);
                }

                if (dir.exists() && dir.isDirectory()) {
                    currentDirectory = dir.getCanonicalPath();
                } else {
                    System.out.println("cd: " + path + ": No such file or directory");
                }
            }

            else if (input.startsWith("type ")) {
                List<String> parts = parse(input);
                String cmd = parts.get(1);

                if (cmd.equals("echo") ||
                    cmd.equals("exit") ||
                    cmd.equals("type") ||
                    cmd.equals("pwd") ||
                    cmd.equals("cd")) {

                    System.out.println(cmd + " is a shell builtin");
                } else {
                    String path = findExecutable(cmd);

                    if (path != null) {
                        System.out.println(cmd + " is " + path);
                    } else {
                        System.out.println(cmd + ": not found");
                    }
                }
            }

            else {
                List<String> partsList = parse(input);

                if (partsList.isEmpty()) continue;

                String command = partsList.get(0);
                String path = findExecutable(command);

                if (path != null) {
                    ProcessBuilder pb = new ProcessBuilder(partsList);
                    pb.directory(new File(currentDirectory));

                    Process process = pb.start();

                    process.getInputStream().transferTo(System.out);
                    process.getErrorStream().transferTo(System.err);

                    process.waitFor();
                } else {
                    System.out.println(input + ": command not found");
                }
            }
        }
    }

    // ✅ SINGLE QUOTE PARSER (CORE OF THIS STAGE)
    private static List<String> parse(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingleQuote = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (c == '\'') {
                inSingleQuote = !inSingleQuote;
                continue; // remove quotes
            }

            if (!inSingleQuote && Character.isWhitespace(c)) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }

        if (current.length() > 0) {
            tokens.add(current.toString());
        }

        return tokens;
    }

    private static String findExecutable(String command) {
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) {
            return null;
        }

        String[] paths = pathEnv.split(File.pathSeparator);

        for (String path : paths) {
            File file = new File(path, command);

            if (file.exists() && file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }

        return null;
    }
}
