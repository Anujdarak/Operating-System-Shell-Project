import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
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
            if (input == null || input.trim().isEmpty()) continue;

            input = input.trim();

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
                    if (home != null) currentDirectory = home;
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
                if (parts.size() < 2) continue;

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

            else if (input.equals("jobs")) {
                // still empty (future stage)
            }

            else {
                List<String> parts = parse(input);
                if (parts.isEmpty()) continue;

                boolean background = false;

                // 🔥 detect &
                if (parts.get(parts.size() - 1).equals("&")) {
                    background = true;
                    parts.remove(parts.size() - 1);
                }

                List<String> commandParts = new ArrayList<>();

                String outFile = null;
                String errFile = null;

                boolean appendOut = false;
                boolean appendErr = false;

                for (int i = 0; i < parts.size(); i++) {
                    String p = parts.get(i);

                    if (p.equals(">") || p.equals("1>")) {
                        outFile = parts.get(++i);
                        appendOut = false;
                    }

                    else if (p.equals(">>") || p.equals("1>>")) {
                        outFile = parts.get(++i);
                        appendOut = true;
                    }

                    else if (p.equals("2>")) {
                        errFile = parts.get(++i);
                        appendErr = false;
                    }

                    else if (p.equals("2>>")) {
                        errFile = parts.get(++i);
                        appendErr = true;
                    }

                    else {
                        commandParts.add(p);
                    }
                }

                String command = commandParts.get(0);
                String path = findExecutable(command);

                if (path != null) {
                    ProcessBuilder pb = new ProcessBuilder(commandParts);
                    pb.directory(new File(currentDirectory));

                    Process process = pb.start();

                    int pid = (int) process.pid(); // Java 9+

                    if (background) {
                        System.out.println("[1] " + pid);
                        // DO NOT WAIT → background execution
                        continue;
                    }

                    // stdout
                    if (outFile != null) {
                        File out = new File(outFile);
                        if (out.getParentFile() != null) out.getParentFile().mkdirs();

                        try (PrintStream ps = new PrintStream(
                                new FileOutputStream(out, appendOut))) {
                            process.getInputStream().transferTo(ps);
                        }
                    } else {
                        process.getInputStream().transferTo(System.out);
                    }

                    // stderr
                    if (errFile != null) {
                        File err = new File(errFile);
                        if (err.getParentFile() != null) err.getParentFile().mkdirs();

                        try (PrintStream ps = new PrintStream(
                                new FileOutputStream(err, appendErr))) {
                            process.getErrorStream().transferTo(ps);
                        }
                    } else {
                        process.getErrorStream().transferTo(System.err);
                    }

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
                || cmd.equals("cd")
                || cmd.equals("jobs");
    }

    private static List<String> parse(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingle = false;
        boolean inDouble = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (!inSingle && !inDouble && c == '\\') {
                if (i + 1 < input.length()) {
                    i++;
                    current.append(input.charAt(i));
                }
                continue;
            }

            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
                continue;
            }

            if (c == '"' && !inSingle) {
                inDouble = !inDouble;
                continue;
            }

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

            if (!inSingle && !inDouble && Character.isWhitespace(c)) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }

            current.append(c);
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
