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

            String input = sc.nextLine().trim();
            if (input.isEmpty()) continue;

            if (input.equals("exit")) {
                System.exit(0);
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

                File dir = new File(path);

                if (!dir.isAbsolute()) {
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

                if (isBuiltin(cmd)) {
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
                List<String> parts = parse(input);

                if (parts.isEmpty()) continue;

                String command = parts.get(0);
                String path = findExecutable(command);

                if (path != null) {
                    ProcessBuilder pb = new ProcessBuilder(parts);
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

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("echo")
                || cmd.equals("exit")
                || cmd.equals("type")
                || cmd.equals("pwd")
                || cmd.equals("cd");
    }

    private static List<String> parse(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingle = false;
        boolean inDouble = false;
        boolean escape = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            // OUTSIDE QUOTES ESCAPE
            if (!inSingle && !inDouble && escape == false && c == '\\') {
                escape = true;
                continue;
            }

            // ESCAPE HANDLING
            if (escape) {
                current.append(c);
                escape = false;
                continue;
            }

            // SINGLE QUOTES
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
                continue;
            }

            // DOUBLE QUOTES WITH ESCAPES
            if (c == '"' && !inSingle) {
                inDouble = !inDouble;
                continue;
            }

            // WHITESPACE SPLIT (only outside quotes)
            if (!inSingle && !inDouble && Character.isWhitespace(c)) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }

            // INSIDE DOUBLE QUOTES ESCAPE RULES
            if (inDouble && c == '\\') {
                if (i + 1 < input.length()) {
                    char next = input.charAt(i + 1);

                    if (next == '"' || next == '\\') {
                        current.append(next);
                        i++;
                        continue;
                    }
                }
                current.append(c);
                continue;
            }

            current.append(c);
        }

        if (escape) {
            current.append('\\');
        }

        if (current.length() > 0) {
            tokens.add(current.toString());
        }

        return tokens;
    }

    private static String findExecutable(String command) {
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) return null;

        String[] paths = pathEnv.split(File.pathSeparator);

        for (String p : paths) {
            File file = new File(p, command);

            if (file.exists() && file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }

        return null;
    }
}
