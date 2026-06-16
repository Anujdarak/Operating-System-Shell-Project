import java.io.ByteArrayOutputStream;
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

                List<List<String>> pipeline = new ArrayList<>();
                List<String> currentStage = new ArrayList<>();
                boolean invalidPipeline = false;

                for (String part : parts) {
                    if (part.equals("|")) {
                        if (currentStage.isEmpty()) {
                            invalidPipeline = true;
                            break;
                        }
                        pipeline.add(currentStage);
                        currentStage = new ArrayList<>();
                    } else {
                        currentStage.add(part);
                    }
                }

                if (invalidPipeline || currentStage.isEmpty()) {
                    continue;
                }
                pipeline.add(currentStage);

                if (pipeline.size() > 1) {
                    try {
                        executePipeline(pipeline, currentDirectory, background);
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

    private static void executePipeline(List<List<String>> pipeline, String currentDirectory, boolean background) throws Exception {
        if (pipeline.isEmpty()) return;

        List<Process> processes = new ArrayList<>();
        List<Thread> pipeThreads = new ArrayList<>();

        String currentInput = null;
        boolean previousWasBuiltin = false;

        for (int stage = 0; stage < pipeline.size(); stage++) {
            List<String> cmd = pipeline.get(stage);
            boolean isBuiltin = isBuiltin(cmd.get(0));
            boolean isLastStage = (stage == pipeline.size() - 1);

            if (isBuiltin) {
                if (!previousWasBuiltin && currentInput == null && !processes.isEmpty()) {
                    currentInput = readProcessOutput(processes.get(processes.size() - 1));
                }
                currentInput = executeBuiltinCommand(cmd, currentDirectory);
                previousWasBuiltin = true;
                continue;
            }

            if (findExecutable(cmd.get(0), currentDirectory) == null) {
                System.out.println(cmd.get(0) + ": command not found");
                return;
            }

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(new File(currentDirectory));
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);

            if (currentInput != null) {
                pb.redirectInput(ProcessBuilder.Redirect.PIPE);
            } else if (stage == 0) {
                pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
            } else {
                pb.redirectInput(ProcessBuilder.Redirect.PIPE);
            }

            pb.redirectOutput(isLastStage ? ProcessBuilder.Redirect.INHERIT : ProcessBuilder.Redirect.PIPE);

            Process process = pb.start();

            if (currentInput != null) {
                try (OutputStream stdin = process.getOutputStream()) {
                    stdin.write(currentInput.getBytes("UTF-8"));
                    stdin.flush();
                }
            } else if (stage > 0) {
                Process prevProcess = processes.get(processes.size() - 1);
                Thread pipeThread = pipeProcesses(prevProcess, process);
                pipeThreads.add(pipeThread);
            }

            processes.add(process);
            currentInput = null;
            previousWasBuiltin = false;
        }

        if (!background) {
            for (Thread thread : pipeThreads) {
                thread.join();
            }
            for (Process process : processes) {
                process.waitFor();
            }
            if (currentInput != null && !currentInput.isEmpty() && (pipeline.isEmpty() || isBuiltin(pipeline.get(pipeline.size() - 1).get(0)))) {
                System.out.print(currentInput);
            }
        } else if (!processes.isEmpty()) {
            String cmdString = buildPipelineString(pipeline);
            Process last = processes.get(processes.size() - 1);
            int id = allocateJobId();
            Job job = new Job(id, last.pid(), cmdString, last);
            jobs.add(job);
            System.out.println("[" + job.id + "] " + job.pid);
        } else if (currentInput != null && !currentInput.isEmpty()) {
            System.out.print(currentInput);
        }
    }

    private static Thread pipeProcesses(Process from, Process to) {
        Thread thread = new Thread(() -> {
            try (InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream()) {
                byte[] buffer = new byte[4096];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    out.write(buffer, 0, len);
                    out.flush();
                }
            } catch (Exception e) {
                // Silently handle exceptions in pipe thread
            }
        });
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static String readProcessOutput(Process process) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (InputStream in = process.getInputStream()) {
            byte[] buffer = new byte[4096];
            int len;
            while ((len = in.read(buffer)) != -1) {
                output.write(buffer, 0, len);
            }
        }
        process.waitFor();
        return output.toString("UTF-8");
    }

    private static String buildPipelineString(List<List<String>> pipeline) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pipeline.size(); i++) {
            if (i > 0) sb.append(" | ");
            sb.append(String.join(" ", pipeline.get(i)));
        }
        return sb.toString();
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
