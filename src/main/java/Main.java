import java.util.*;
import java.io.*;

public class Main {

    static final String[] BUILTINS = {"echo", "exit", "type", "pwd", "cd", "jobs"};
    static List<Process> jobProcesses = new ArrayList<>();
    static List<long[]> jobList = new ArrayList<>();
    static List<String> jobCommands = new ArrayList<>();
    static int nextJobNumber = 1;

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            // Check for completed jobs before showing prompt
            checkCompletedJobs();

            System.out.print("$ ");
            System.out.flush();

            if (!scanner.hasNextLine()) break;
            String input = scanner.nextLine();
            if (input.trim().isEmpty()) continue;

            if (input.contains("|")) {
                handlePipeline(input);
                continue;
            }

            boolean background = false;
            if (input.trim().endsWith("&")) {
                background = true;
                input = input.trim();
                input = input.substring(0, input.length() - 1).trim();
            }

            RedirectInfo ri = parseRedirection(input);
            List<String> parts = parseInput(ri.command);
            if (parts.isEmpty()) continue;
            String command = parts.get(0);

            PrintStream originalOut = System.out;
            PrintStream originalErr = System.err;

            if (ri.stdoutFile != null) {
                File f = new File(ri.stdoutFile);
                if (f.getParentFile() != null) f.getParentFile().mkdirs();
                PrintStream ps = new PrintStream(new FileOutputStream(f, ri.stdoutAppend));
                System.setOut(ps);
            }
            if (ri.stderrFile != null) {
                File f = new File(ri.stderrFile);
                if (f.getParentFile() != null) f.getParentFile().mkdirs();
                PrintStream ps = new PrintStream(new FileOutputStream(f, ri.stderrAppend));
                System.setErr(ps);
            }

            try {
                switch (command) {
                    case "exit":
                        int code = (parts.size() > 1) ? Integer.parseInt(parts.get(1)) : 0;
                        System.exit(code);
                        break;
                    case "echo":
                        System.out.println(String.join(" ", parts.subList(1, parts.size())));
                        break;
                    case "type":
                        if (parts.size() < 2) {
                            System.out.println("type: missing argument");
                        } else {
                            String target = parts.get(1);
                            if (isBuiltin(target)) {
                                System.out.println(target + " is a shell builtin");
                            } else {
                                String path = findInPath(target);
                                if (path != null) {
                                    System.out.println(target + " is " + path);
                                } else {
                                    System.out.println(target + ": not found");
                                }
                            }
                        }
                        break;
                    case "pwd":
                        System.out.println(System.getProperty("user.dir"));
                        break;
                    case "cd":
                        String home = System.getenv("HOME");
                        if (home == null) home = System.getProperty("user.home");
                        String cdPath;
                        if (parts.size() < 2 || parts.get(1).equals("~")) {
                            cdPath = home;
                        } else {
                            cdPath = parts.get(1).replace("~", home);
                        }
                        File dir = new File(cdPath);
                        if (!dir.isAbsolute()) {
                            dir = new File(System.getProperty("user.dir"), cdPath);
                        }
                        if (dir.exists() && dir.isDirectory()) {
                            System.setProperty("user.dir", dir.getCanonicalPath());
                        } else {
                            System.out.println("cd: " + cdPath + ": No such file or directory");
                        }
                        break;
                    case "jobs":
                        List<long[]> remaining = new ArrayList<>();
                        List<String> remainingCmds = new ArrayList<>();
                        List<Process> remainingProcs = new ArrayList<>();
                        for (int i = 0; i < jobList.size(); i++) {
                            long pid = jobList.get(i)[1];
                            boolean alive = ProcessHandle.of(pid)
                                .map(ProcessHandle::isAlive).orElse(false);
                            String marker;
                            if (i == jobList.size() - 1) marker = "+";
                            else if (i == jobList.size() - 2) marker = "-";
                            else marker = " ";
                            if (!alive) {
                                System.out.println("[" + jobList.get(i)[0] + "]" + marker
                                    + "  Done                    " + jobCommands.get(i));
                            } else {
                                System.out.println("[" + jobList.get(i)[0] + "]" + marker
                                    + "  Running                 " + jobCommands.get(i) + " &");
                                remaining.add(jobList.get(i));
                                remainingCmds.add(jobCommands.get(i));
                                remainingProcs.add(jobProcesses.get(i));
                            }
                        }
                        jobList = remaining;
                        jobCommands = remainingCmds;
                        jobProcesses = remainingProcs;
                        break;
                    default:
                        String execPath = findInPath(command);
                        if (execPath != null) {
                            if (background) {
                                runBackground(parts, ri, originalOut);
                            } else {
                                runExternal(parts, ri);
                            }
                        } else {
                            System.err.println(command + ": command not found");
                        }
                        break;
                }
            } finally {
                System.out.flush();
                System.err.flush();
                System.setOut(originalOut);
                System.setErr(originalErr);
            }
        }
        scanner.close();
    }

    // Check for completed jobs and print Done before prompt
    static void checkCompletedJobs() {
        List<long[]> remaining = new ArrayList<>();
        List<String> remainingCmds = new ArrayList<>();
        List<Process> remainingProcs = new ArrayList<>();
        for (int i = 0; i < jobList.size(); i++) {
            long pid = jobList.get(i)[1];
            boolean alive = ProcessHandle.of(pid)
                .map(ProcessHandle::isAlive).orElse(false);
            if (!alive) {
                String marker = "+";
                System.out.println("[" + jobList.get(i)[0] + "]" + marker
                    + "  Done                    " + jobCommands.get(i));
            } else {
                remaining.add(jobList.get(i));
                remainingCmds.add(jobCommands.get(i));
                remainingProcs.add(jobProcesses.get(i));
            }
        }
        jobList = remaining;
        jobCommands = remainingCmds;
        jobProcesses = remainingProcs;
    }

    static void handlePipeline(String input) throws Exception {
        List<String> segments = splitByPipe(input);
        List<ProcessBuilder> builders = new ArrayList<>();
        for (String segment : segments) {
            segment = segment.trim();
            List<String> parts = parseInput(segment);
            if (parts.isEmpty()) continue;
            String cmd = parts.get(0);
            if (isBuiltin(cmd)) {
                List<String> shellCmd = new ArrayList<>();
                shellCmd.add("sh");
                shellCmd.add("-c");
                shellCmd.add(segment);
                builders.add(new ProcessBuilder(shellCmd));
            } else {
                String execPath = findInPath(cmd);
                if (execPath != null) {
                    builders.add(new ProcessBuilder(parts));
                } else {
                    System.err.println(cmd + ": command not found");
                    return;
                }
            }
        }
        if (builders.isEmpty()) return;
        for (ProcessBuilder pb : builders) {
            pb.directory(new File(System.getProperty("user.dir")));
        }
        List<Process> processes = ProcessBuilder.startPipeline(builders);
        Process last = processes.get(processes.size() - 1);
        BufferedReader reader = new BufferedReader(new InputStreamReader(last.getInputStream()));
        String line;
        while ((line = reader.readLine()) != null) {
            System.out.println(line);
        }
        for (Process p : processes) p.waitFor();
    }

    static List<String> splitByPipe(String input) {
        List<String> segments = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingle = false, inDouble = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\'' && !inDouble) inSingle = !inSingle;
            else if (c == '"' && !inSingle) inDouble = !inDouble;
            else if (c == '|' && !inSingle && !inDouble) {
                segments.add(current.toString());
                current = new StringBuilder();
                continue;
            }
            current.append(c);
        }
        segments.add(current.toString());
        return segments;
    }

    static void runBackground(List<String> parts, RedirectInfo ri, PrintStream out) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(parts);
        pb.directory(new File(System.getProperty("user.dir")));
        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
        if (ri.stdoutFile != null) {
            File f = new File(ri.stdoutFile);
            pb.redirectOutput(ri.stdoutAppend ? ProcessBuilder.Redirect.appendTo(f) : ProcessBuilder.Redirect.to(f));
        } else pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        if (ri.stderrFile != null) {
            File f = new File(ri.stderrFile);
            pb.redirectError(ri.stderrAppend ? ProcessBuilder.Redirect.appendTo(f) : ProcessBuilder.Redirect.to(f));
        } else pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        Process p = pb.start();
        int jobNum = nextJobNumber++;
        jobList.add(new long[]{jobNum, p.pid()});
        jobCommands.add(String.join(" ", parts));
        jobProcesses.add(p);
        out.println("[" + jobNum + "] " + p.pid());
        out.flush();
    }

    static class RedirectInfo {
        String command;
        String stdoutFile = null;
        boolean stdoutAppend = false;
        String stderrFile = null;
        boolean stderrAppend = false;
    }

    static RedirectInfo parseRedirection(String input) {
        RedirectInfo ri = new RedirectInfo();
        List<String> tokens = tokenizeForRedirect(input);
        List<String> cmdTokens = new ArrayList<>();
        for (int t = 0; t < tokens.size(); t++) {
            String tok = tokens.get(t);
            if (tok.equals(">>") || tok.equals("1>>")) {
                if (t + 1 < tokens.size()) { ri.stdoutFile = tokens.get(++t); ri.stdoutAppend = true; }
            } else if (tok.equals("2>>")) {
                if (t + 1 < tokens.size()) { ri.stderrFile = tokens.get(++t); ri.stderrAppend = true; }
            } else if (tok.equals(">") || tok.equals("1>")) {
                if (t + 1 < tokens.size()) { ri.stdoutFile = tokens.get(++t); ri.stdoutAppend = false; }
            } else if (tok.equals("2>")) {
                if (t + 1 < tokens.size()) { ri.stderrFile = tokens.get(++t); ri.stderrAppend = false; }
            } else { cmdTokens.add(tok); }
        }
        ri.command = String.join(" ", cmdTokens);
        return ri;
    }

    static List<String> tokenizeForRedirect(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int i = 0;
        while (i < input.length()) {
            char c = input.charAt(i);
            if (c == '\'') {
                current.append(c); i++;
                while (i < input.length() && input.charAt(i) != '\'') current.append(input.charAt(i++));
                if (i < input.length()) current.append(input.charAt(i++));
            } else if (c == '"') {
                current.append(c); i++;
                while (i < input.length() && input.charAt(i) != '"') {
                    if (input.charAt(i) == '\\') current.append(input.charAt(i++));
                    if (i < input.length()) current.append(input.charAt(i++));
                }
                if (i < input.length()) current.append(input.charAt(i++));
            } else if (c == ' ' || c == '\t') {
                if (current.length() > 0) { tokens.add(current.toString()); current = new StringBuilder(); }
                i++;
            } else if (c == '2' && i+1 < input.length() && input.charAt(i+1) == '>') {
                if (current.length() > 0) { tokens.add(current.toString()); current = new StringBuilder(); }
                if (i+2 < input.length() && input.charAt(i+2) == '>') { tokens.add("2>>"); i+=3; }
                else { tokens.add("2>"); i+=2; }
            } else if (c == '1' && i+1 < input.length() && input.charAt(i+1) == '>') {
                if (current.length() > 0) { tokens.add(current.toString()); current = new StringBuilder(); }
                if (i+2 < input.length() && input.charAt(i+2) == '>') { tokens.add("1>>"); i+=3; }
                else { tokens.add("1>"); i+=2; }
            } else if (c == '>') {
                if (current.length() > 0) { tokens.add(current.toString()); current = new StringBuilder(); }
                if (i+1 < input.length() && input.charAt(i+1) == '>') { tokens.add(">>"); i+=2; }
                else { tokens.add(">"); i++; }
            } else { current.append(c); i++; }
        }
        if (current.length() > 0) tokens.add(current.toString());
        return tokens;
    }

    static List<String> parseInput(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int i = 0;
        while (i < input.length()) {
            char c = input.charAt(i);
            if (c == '\'') {
                i++;
                while (i < input.length() && input.charAt(i) != '\'') { current.append(input.charAt(i)); i++; }
                i++;
            } else if (c == '"') {
                i++;
                while (i < input.length() && input.charAt(i) != '"') {
                    if (input.charAt(i) == '\\' && i+1 < input.length()) {
                        char next = input.charAt(i+1);
                        if (next == '"' || next == '\\' || next == '$' || next == '\n') { current.append(next); i += 2; }
                        else { current.append('\\'); i++; }
                    } else { current.append(input.charAt(i)); i++; }
                }
                i++;
            } else if (c == '\\') {
                if (i+1 < input.length()) { current.append(input.charAt(i+1)); i += 2; }
                else i++;
            } else if (c == ' ' || c == '\t') {
                if (current.length() > 0) { tokens.add(current.toString()); current = new StringBuilder(); }
                i++;
            } else { current.append(c); i++; }
        }
        if (current.length() > 0) tokens.add(current.toString());
        return tokens;
    }

    static boolean isBuiltin(String cmd) {
        for (String b : BUILTINS) { if (b.equals(cmd)) return true; }
        return false;
    }

    static String findInPath(String cmd) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;
        for (String d : pathEnv.split(File.pathSeparator)) {
            File f = new File(d, cmd);
            if (f.exists() && f.canExecute()) return f.getAbsolutePath();
        }
        return null;
    }

    static void runExternal(List<String> parts, RedirectInfo ri) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(parts);
        pb.directory(new File(System.getProperty("user.dir")));
        if (ri.stdoutFile != null) {
            File f = new File(ri.stdoutFile);
            pb.redirectOutput(ri.stdoutAppend ? ProcessBuilder.Redirect.appendTo(f) : ProcessBuilder.Redirect.to(f));
        } else pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        if (ri.stderrFile != null) {
            File f = new File(ri.stderrFile);
            pb.redirectError(ri.stderrAppend ? ProcessBuilder.Redirect.appendTo(f) : ProcessBuilder.Redirect.to(f));
        } else pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
        Process p = pb.start();
        p.waitFor();
    }
}