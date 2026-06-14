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
            String input = scanner.nextLine().trim();
            if (input.isEmpty()) continue;

            String[] parts = input.split("\\s+");
            String command = parts[0];

            switch (command) {

                case "exit":
                    int code = (parts.length > 1) ? Integer.parseInt(parts[1]) : 0;
                    System.exit(code);
                    break;

                case "echo":
                    System.out.println(input.substring(4).trim());
                    break;

                case "type":
                    if (parts.length < 2) {
                        System.out.println("type: missing argument");
                    } else {
                        String target = parts[1];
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
                    if (parts.length < 2 || parts[1].equals("~")) {
                        cdPath = home;
                    } else {
                        cdPath = parts[1].replace("~", home);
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

    static void runExternal(String[] parts) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(parts);
        pb.inheritIO();
        Process p = pb.start();
        p.waitFor();
    }
}