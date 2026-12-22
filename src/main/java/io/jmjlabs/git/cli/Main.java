package io.jmjlabs.git.cli;

import io.jmjlabs.git.GitEngine;
import io.jmjlabs.git.GitException;
import io.jmjlabs.git.demo.DemoEngine;
import io.jmjlabs.git.disk.DiskGitStorage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        if (args.length == 0) {
            printUsage();
            System.exit(2);
        }
        if ("--demo".equals(args[0]) || "-demo".equals(args[0])) {
            System.out.print(DemoEngine.runCliDemo());
            return;
        }

        Path repoDir = Path.of(".").toAbsolutePath().normalize();
        DiskGitStorage storage = new DiskGitStorage(repoDir);
        GitEngine git = new GitEngine(storage);

        try {
            switch (args[0]) {
                case "init" -> {
                    git.init();
                    System.out.println("Initialized empty Git repository in " + repoDir.resolve(".git"));
                }
                case "hash-object" -> {
                    boolean write = args.length >= 3 && "-w".equals(args[1]);
                    String path = write ? args[2] : args[1];
                    byte[] data = Files.readAllBytes(repoDir.resolve(path));
                    System.out.println(git.hashObject("blob", data, write));
                }
                case "cat-file" -> {
                    String flag = args[1];
                    String sha = args[2];
                    if ("-p".equals(flag)) {
                        System.out.println(git.catFilePretty(sha));
                    } else if ("-t".equals(flag)) {
                        System.out.println(git.readObject(sha).type());
                    } else if ("-s".equals(flag)) {
                        System.out.println(git.readObject(sha).body().length);
                    }
                }
                case "add" -> {
                    if (".".equals(args[1]) || "-A".equals(args[1])) {
                        git.addAll();
                    } else {
                        git.add(args[1]);
                    }
                }
                case "write-tree" -> System.out.println(git.writeTree());
                case "commit" -> {
                    String msg = (args.length >= 3 && "-m".equals(args[1])) ? args[2] : "commit";
                    String sha = git.commit(msg, System.getenv().getOrDefault("GIT_AUTHOR_NAME", "Jinto Josan <jinto@jmjlabs.io>"),
                            System.currentTimeMillis() / 1000L);
                    System.out.println("[" + storage.readHead() + " " + sha.substring(0, 7) + "] " + msg);
                }
                case "branch" -> {
                    if (args.length == 1) {
                        storage.listBranches().forEach((b, sha) -> System.out.println(b + "\t" + sha));
                    } else {
                        git.createBranch(args[1]);
                    }
                }
                case "checkout" -> {
                    git.checkout(args[1]);
                    System.out.println("Switched to " + args[1]);
                }
                case "log" -> {
                    for (GitEngine.CommitInfo ci : git.log()) {
                        System.out.println("commit " + ci.sha1Hex());
                        System.out.println("Author: " + ci.authorLine() + "\n\n    " + ci.message() + "\n");
                    }
                }
                case "diff" -> {
                    String patch = git.diffWorktreeAgainstHead();
                    if (!patch.isEmpty()) {
                        System.out.println(patch);
                    }
                }
                default -> {
                    printUsage();
                    System.exit(2);
                }
            }
        } catch (GitException | IOException ex) {
            System.err.println("infra-git: " + ex.getMessage());
            System.exit(1);
        }
    }

    private static void printUsage() {
        System.err.println("usage: infra-git <init | hash-object [-w] file | cat-file -p|-t|-s sha | add .|file | write-tree | commit -m msg | branch [name] | checkout ref | log | diff>");
    }
}
