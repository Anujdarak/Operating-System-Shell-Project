import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Scanner;
import java.util.Set;

public class Main {

    private static class Job {
        final int id;
        final long pid;
        final String command;
        final Process process;

        Job(int id, long pid, String command, Process process) {
            this.id = id;
            this.pid = pid;
            this.command = command;
            this.process = process;
        }
    }

    private static final List<Job> jobs = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);
        String currentDirectory = System.getProperty("user.dir");

        while (true) {
            reapJobs(true);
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
                String cmd = parts.get(1);

                if (isBuiltin(cmd)) {
                    System.out.println(cmd + " is a shell builtin");
                } else {
                    String path = findExecutable(cmd, currentDirectory);
                    if (path != null) {
                        System.out.println(cmd + " is " + path);
                    } else {
                        System.out.println(cmd + ": not found");
                    }
                }
            }

            else if (input.equals("jobs")) {
                List<Job> original = new ArrayList<>(jobs);
                List<Job> doneJobs = reapJobs(false);
                if (original.isEmpty()) continue;

                Job mostRecent = original.get(original.size() - 1);
                Job secondMost = (original.size() >= 2) ? original.get(original.size() - 2) : null;

                List<Job> display = new ArrayList<>(original);
                display.sort((a, b) -> Integer.compare(a.id, b.id));

                for (Job j : display) {
                    String marker;
                    if (j == mostRecent) marker = "+";
                    else if (j == secondMost) marker = "-";
                    else marker = " ";

                    String status;
                    String suffix;
                    if (doneJobs.contains(j)) {
                        status = "Done";
                        suffix = "";
                    } else {
                        status = "Running";
                        suffix = " &";
                    }

                    int pad = 24 - status.length();
                    if (pad < 0) pad = 0;
                    StringBuilder sb = new StringBuilder();
                    for (int k = 0; k < pad; k++) sb.append(' ');

                    System.out.println("[" + j.id + "]" + marker + "  " + status + sb.toString() + j.command + suffix);
                }
            }

            else {
                List<String> parts = parse(input);
                if (parts.isEmpty()) continue;

                boolean background = false;

                if (parts.get(parts.size() - 1).equals("&")) {
                    background = true;
                    parts.remove(parts.size() - 1);
                }

                // Check for pipeline
                int pipeIndex = -1;
                for (int i = 0; i < parts.size(); i++) {
                    if (parts.get(i).equals("|")) {
                        pipeIndex = i;
                        break;
                    }
                }

                if (pipeIndex != -1) {
                    // Handle pipeline
                    List<String> leftCmd = new ArrayList<>();
                    List<String> rightCmd = new ArrayList<>();

                    for (int i = 0; i < pipeIndex; i++) {
                        leftCmd.add(parts.get(i));
                    }

                    for (int i = pipeIndex + 1; i < parts.size(); i++) {
                        rightCmd.add(parts.get(i));
                    }

                    if (leftCmd.isEmpty() || rightCmd.isEmpty()) continue;

                    try {
                        executePipeline(leftCmd, rightCmd, currentDirectory, background);
                    } catch (Exception e) {
                        System.out.println("Error executing pipeline: " + e.getMessage());
                    }
                } else {
                    // Handle single command
                    List<String> cmdParts = new ArrayList<>();

                    String outFile = null;
                    String errFile = null;
                    boolean appendOut = false;
                    boolean appendErr = false;

                    for (int i = 0; i < parts.size(); i++) {
                        String p = parts.get(i);

                        if (p.equals(">") || p.equals("1>")) {
                            outFile = parts.get(++i);
                            appendOut = false;
                        } else if (p.equals(">>") || p.equals("1>>")) {
                            outFile = parts.get(++i);
                            appendOut = true;
                        } else if (p.equals("2>")) {
                            errFile = parts.get(++i);
                            appendErr = false;
                        } else if (p.equals("2>>")) {
                            errFile = parts.get(++i);
                            appendErr = true;
                        } else {
                            cmdParts.add(p);
                        }
                    }

                    if (cmdParts.isEmpty()) continue;

                    if (findExecutable(cmdParts.get(0), currentDirectory) == null) {
                        System.out.println(input + ": command not found");
                        continue;
                    }

                    ProcessBuilder pb = new ProcessBuilder(cmdParts);
                    pb.directory(new File(currentDirectory));

                    // Configure stdout redirection
                    if (outFile != null) {
                        File out = new File(outFile);
                        if (!out.isAbsolute()) out = new File(currentDirectory, outFile);
                        if (out.getParentFile() != null) out.getParentFile().mkdirs();
                        pb.redirectOutput(appendOut ? ProcessBuilder.Redirect.appendTo(out) : ProcessBuilder.Redirect.to(out));
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                    }

                    // Configure stderr redirection
                    if (errFile != null) {
                        File err = new File(errFile);
                        if (!err.isAbsolute()) err = new File(currentDirectory, errFile);
                        if (err.getParentFile() != null) err.getParentFile().mkdirs();
                        pb.redirectError(appendErr ? ProcessBuilder.Redirect.appendTo(err) : ProcessBuilder.Redirect.to(err));
                    } else {
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }

                    Process process = pb.start();
                    int pid = (int) process.pid();

                    if (background) {
                        String cmdString = String.join(" ", cmdParts);
                        int id = allocateJobId();
                        Job job = new Job(id, pid, cmdString, process);
                        jobs.add(job);
                        System.out.println("[" + job.id + "] " + job.pid);
                        continue;
                    }

                    process.waitFor();
                }
            }
        }
    }

    private static void executePipeline(List<String> leftCmd, List<String> rightCmd, 
                                       String currentDirectory, boolean background) throws Exception {
        boolean leftIsBuiltin = isBuiltin(leftCmd.get(0));
        boolean rightIsBuiltin = isBuiltin(rightCmd.get(0));

        if (leftIsBuiltin && rightIsBuiltin) {
            // Both are built-ins
            String leftOutput = executeBuiltinCommand(leftCmd, currentDirectory);
            executeBuiltinWithInput(rightCmd, leftOutput, currentDirectory);
        } else if (leftIsBuiltin && !rightIsBuiltin) {
            // Left is built-in, right is external
            String leftOutput = executeBuiltinCommand(leftCmd, currentDirectory);
            byte[] inputBytes = leftOutput.getBytes("UTF-8");
            
            if (findExecutable(rightCmd.get(0), currentDirectory) == null) {
                System.out.println(rightCmd.get(0) + ": command not found");
                return;
            }
            
            ProcessBuilder pb = new ProcessBuilder(rightCmd);
            pb.directory(new File(currentDirectory));
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            Process process = pb.start();
            
            // Write the built-in output to the process's stdin
            try (OutputStream out = process.getOutputStream()) {
                out.write(inputBytes);
                out.flush();
            }
            
            if (!background) {
                process.waitFor();
            } else {
                String cmdString = String.join(" ", leftCmd) + " | " + String.join(" ", rightCmd);
                int id = allocateJobId();
                Job job = new Job(id, process.pid(), cmdString, process);
                jobs.add(job);
                System.out.println("[" + job.id + "] " + job.pid);
            }
        } else if (!leftIsBuiltin && rightIsBuiltin) {
            // Left is external, right is built-in
            if (findExecutable(leftCmd.get(0), currentDirectory) == null) {
                System.out.println(leftCmd.get(0) + ": command not found");
                return;
            }
            
            ProcessBuilder pb = new ProcessBuilder(leftCmd);
            pb.directory(new File(currentDirectory));
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            Process process = pb.start();
            
            // Read output from process and pass to built-in (if it uses stdin)
            StringBuilder input = new StringBuilder();
            try (InputStream in = process.getInputStream()) {
                byte[] buffer = new byte[4096];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    input.append(new String(buffer, 0, len, "UTF-8"));
                }
            }
            
            process.waitFor();
            
            // Execute the built-in (it may or may not use the input)
            executeBuiltinWithInput(rightCmd, input.toString(), currentDirectory);
        } else {
            // Both are external - original implementation
            if (findExecutable(leftCmd.get(0), currentDirectory) == null) {
                System.out.println(leftCmd.get(0) + ": command not found");
                return;
            }
            if (findExecutable(rightCmd.get(0), currentDirectory) == null) {
                System.out.println(rightCmd.get(0) + ": command not found");
                return;
            }

            ProcessBuilder pb1 = new ProcessBuilder(leftCmd);
            pb1.directory(new File(currentDirectory));
            pb1.redirectError(ProcessBuilder.Redirect.INHERIT);
            Process process1 = pb1.start();

            ProcessBuilder pb2 = new ProcessBuilder(rightCmd);
            pb2.directory(new File(currentDirectory));
            pb2.redirectError(ProcessBuilder.Redirect.INHERIT);
            pb2.redirectInput(ProcessBuilder.Redirect.PIPE);
            pb2.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            Process process2 = pb2.start();

            Thread pipeThread = new Thread(() -> {
                try {
                    InputStream in1 = process1.getInputStream();
                    OutputStream out2 = process2.getOutputStream();
                    byte[] buffer = new byte[4096];
                    int len;
                    while ((len = in1.read(buffer)) != -1) {
                        out2.write(buffer, 0, len);
                        out2.flush();
                    }
                    out2.close();
                } catch (Exception e) {
                    // Silently handle exceptions in pipe thread
                }
            });
            pipeThread.setDaemon(true);
            pipeThread.start();

            if (background) {
                String cmdString = String.join(" ", leftCmd) + " | " + String.join(" ", rightCmd);
                int id = allocateJobId();
                Job job = new Job(id, process2.pid(), cmdString, process2);
                jobs.add(job);
                System.out.println("[" + job.id + "] " + job.pid);
            } else {
                process1.waitFor();
                process2.waitFor();
            }
        }
    }

    private static String executeBuiltinCommand(List<String> cmd, String currentDirectory) throws Exception {
        StringBuilder output = new StringBuilder();
        String command = cmd.get(0);
        
        if (command.equals("echo")) {
            for (int i = 1; i < cmd.size(); i++) {
                if (i > 1) output.append(" ");
                output.append(cmd.get(i));
            }
            output.append("\n");
        } else if (command.equals("type")) {
            String arg = cmd.size() > 1 ? cmd.get(1) : "";
            if (isBuiltin(arg)) {
                output.append(arg).append(" is a shell builtin\n");
            } else {
                String path = findExecutable(arg, currentDirectory);
                if (path != null) {
                    output.append(arg).append(" is ").append(path).append("\n");
                } else {
                    output.append(arg).append(": not found\n");
                }
            }
        } else if (command.equals("pwd")) {
            output.append(currentDirectory).append("\n");
        }
        // Note: echo, exit, cd, jobs are handled specially and shouldn't appear in normal pipelines
        
        return output.toString();
    }

    private static void executeBuiltinWithInput(List<String> cmd, String input, String currentDirectory) throws Exception {
        String command = cmd.get(0);
        
        if (command.equals("echo")) {
            for (int i = 1; i < cmd.size(); i++) {
                if (i > 1) System.out.print(" ");
                System.out.print(cmd.get(i));
            }
            System.out.println();
        } else if (command.equals("type")) {
            String arg = cmd.size() > 1 ? cmd.get(1) : "";
            if (isBuiltin(arg)) {
                System.out.println(arg + " is a shell builtin");
            } else {
                String path = findExecutable(arg, currentDirectory);
                if (path != null) {
                    System.out.println(arg + " is " + path);
                } else {
                    System.out.println(arg + ": not found");
                }
            }
        } else if (command.equals("pwd")) {
            System.out.println(currentDirectory);
        }
        // Note: The input parameter is available but not all built-ins use it
    }

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("echo")
                || cmd.equals("exit")
                || cmd.equals("type")
                || cmd.equals("pwd")
                || cmd.equals("cd")
                || cmd.equals("jobs");
    }

    private static String findExecutable(String command, String currentDirectory) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) pathEnv = "";

        // If the command looks like a path, resolve against shell currentDirectory
        File cmdFile = new File(command);
        if (!cmdFile.isAbsolute()) {
            cmdFile = new File(currentDirectory, command);
        }
        if (cmdFile.exists() && cmdFile.isFile() && cmdFile.canExecute()) {
            return cmdFile.getAbsolutePath();
        }

        String[] paths = pathEnv.split(File.pathSeparator);

        for (String p : paths) {
            File file = new File(p, command);
            if (file.exists() && file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }

        return null;
    }

    private static int allocateJobId() {
        Set<Integer> used = new HashSet<>();
        for (Job j : jobs) {
            used.add(j.id);
        }

        int id = 1;
        while (used.contains(id)) {
            id++;
        }
        return id;
    }

    private static List<Job> reapJobs(boolean showDone) {
        List<Job> done = new ArrayList<>();
        if (jobs.isEmpty()) return done;

        Job mostRecent = jobs.get(jobs.size() - 1);
        Job secondMost = (jobs.size() >= 2) ? jobs.get(jobs.size() - 2) : null;

        List<Job> remaining = new ArrayList<>();
        for (Job j : jobs) {
            boolean alive = j.process.isAlive();
            if (alive) {
                try {
                    alive = !j.process.waitFor(0, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }

            if (alive) {
                remaining.add(j);
            } else {
                done.add(j);
                if (showDone) {
                    String marker;
                    if (j == mostRecent) marker = "+";
                    else if (j == secondMost) marker = "-";
                    else marker = " ";
                    String status = "Done";
                    int pad = 24 - status.length();
                    if (pad < 0) pad = 0;
                    StringBuilder sb = new StringBuilder();
                    for (int k = 0; k < pad; k++) sb.append(' ');
                    System.out.println("[" + j.id + "]" + marker + "  " + status + sb.toString() + j.command);
                }
            }
        }

        jobs.clear();
        jobs.addAll(remaining);
        return done;
    }

    private static List<String> parse(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder cur = new StringBuilder();

        boolean inSingle = false;
        boolean inDouble = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (!inSingle && !inDouble && c == '\\') {
                if (i + 1 < input.length()) {
                    i++;
                    cur.append(input.charAt(i));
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
                    char n = input.charAt(i + 1);
                    if (n == '"' || n == '\\') {
                        cur.append(n);
                        i++;
                        continue;
                    }
                }
                cur.append(c);
                continue;
            }

            if (!inSingle && !inDouble && Character.isWhitespace(c)) {
                if (cur.length() > 0) {
                    tokens.add(cur.toString());
                    cur.setLength(0);
                }
                continue;
            }

            cur.append(c);
        }

        if (cur.length() > 0) tokens.add(cur.toString());

        return tokens;
    }
}
