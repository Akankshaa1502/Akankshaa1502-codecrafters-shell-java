import java.util.*;
import java.io.*;

public class Main {

    static final String[] BUILTINS = {"echo", "exit", "type", "pwd", "cd"};

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            System.out.flush();

            if (!scanner.hasNextLine()) break;
            String input = scanner.nextLine();
            if (input.trim().isEmpty()) continue;

            List<String> parts = parseInput(input);
            if (parts.isEmpty()) continue;
            String command = parts.get(0);

            switch (command) {

                case "exit":
                    int code = (parts.size() > 1) ? Integer.parseInt(parts.get(1)) : 0;
                    System.exit(code);
                    break;

                case "echo":
                    List<String> echoArgs = parts.subList(1, parts.size());
                    System.out.println(String.join(" ", echoArgs));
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

                default:
                    String execPath = findInPath(command);
                    if (execPath != null) {
                        runExternal(parts);
                    } else {
                        System.out.println(command + ": command not found");
                    }
                    break;
            }
        }
        scanner.close();
    }

    // This method handles single quotes, double quotes, backslash
    static List<String> parseInput(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int i = 0;

        while (i < input.length()) {
            char c = input.charAt(i);

            if (c == '\'') {
                // Single quote: take everything literally until closing '
                i++;
                while (i < input.length() && input.charAt(i) != '\'') {
                    current.append(input.charAt(i));
                    i++;
                }
                i++; // skip closing quote

            } else if (c == '"') {
                // Double quote: take literally but allow backslash escapes
                i++;
                while (i < input.length() && input.charAt(i) != '"') {
                    if (input.charAt(i) == '\\' && i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '"' || next == '\\' || next == '$' || next == '\n') {
                            current.append(next);
                            i += 2;
                        } else {
                            current.append('\\');
                            i++;
                        }
                    } else {
                        current.append(input.charAt(i));
                        i++;
                    }
                }
                i++; // skip closing quote

            } else if (c == '\\') {
                // Backslash outside quotes: escape next character
                if (i + 1 < input.length()) {
                    current.append(input.charAt(i + 1));
                    i += 2;
                } else {
                    i++;
                }

            } else if (c == ' ' || c == '\t') {
                // Whitespace: end of token
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current = new StringBuilder();
                }
                i++;

            } else {
                current.append(c);
                i++;
            }
        }

        if (current.length() > 0) {
            tokens.add(current.toString());
        }

        return tokens;
    }

    static boolean isBuiltin(String cmd) {
        for (String b : BUILTINS) {
            if (b.equals(cmd)) return true;
        }
        return false;
    }

    static String findInPath(String cmd) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;
        for (String dir : pathEnv.split(File.pathSeparator)) {
            File f = new File(dir, cmd);
            if (f.exists() && f.canExecute()) return f.getAbsolutePath();
        }
        return null;
    }

    static void runExternal(List<String> parts) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(parts);
        pb.inheritIO();
        Process p = pb.start();
        p.waitFor();
    }
}