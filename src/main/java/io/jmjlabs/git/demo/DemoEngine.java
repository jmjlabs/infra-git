package io.jmjlabs.git.demo;

import io.jmjlabs.git.GitEngine;
import io.jmjlabs.git.GitException;
import io.jmjlabs.git.MemoryGitStorage;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

public final class DemoEngine {
    private MemoryGitStorage vfs;
    private GitEngine git;
    private long virtualEpoch = 1_766_400_000L;

    public DemoEngine() {
        bootstrapRepo();
    }

    private void bootstrapRepo() {
        vfs = new MemoryGitStorage();
        git = new GitEngine(vfs);
        git.init();
        vfs.writeWorktreeFile("README.md", "# @jmjlabs infra-git\nMerkle DAG v1\n".getBytes(StandardCharsets.UTF_8));
        vfs.writeWorktreeFile("src/Main.java", "class Main {\n  int version = 1;\n}\n".getBytes(StandardCharsets.UTF_8));
        git.addAll();
        git.commit("Initial commit: Merkle DAG core", "Jinto Josan <jinto@jmjlabs.io>", virtualEpoch);
    }

    public String dispatchJson(String requestJson) {
        String action = extractJsonString(requestJson, "action", "status");
        String filePath = extractJsonString(requestJson, "file_path", "src/Main.java");
        String content = extractJsonString(requestJson, "content", "class Main {\n  int version = 2;\n  String tag = \"java25\";\n}\n");
        String message = extractJsonString(requestJson, "message", "Update Main.java to v2");
        String targetRef = extractJsonString(requestJson, "target_ref", "");

        try {
            StringBuilder out = new StringBuilder();

            switch (action) {
                case "reset" -> {
                    bootstrapRepo();
                    out.append("Re-initialized clean repository on branch main.\n");
                }
                case "write_diff" -> {
                    vfs.writeWorktreeFile(filePath, content.getBytes(StandardCharsets.UTF_8));
                    String patch = git.diffWorktreeAgainstHead();
                    out.append("Updated worktree ").append(filePath).append("\n\n");
                    out.append(patch.isEmpty() ? "(no diff against HEAD)" : patch);
                }
                case "commit_all" -> {
                    vfs.writeWorktreeFile(filePath, content.getBytes(StandardCharsets.UTF_8));
                    git.addAll();
                    virtualEpoch += 120L;
                    String sha = git.commit(message, "Jinto Josan <jinto@jmjlabs.io>", virtualEpoch);
                    out.append("[commit ").append(sha).append("] ").append(message).append("\n\n");
                    out.append("--- Tree Object (cat-file -p ").append(git.parseCommit(sha).treeHex().substring(0, 10)).append("...) ---\n");
                    out.append(git.catFilePretty(git.parseCommit(sha).treeHex()));
                }
                case "branch_checkout" -> {
                    String bName = targetRef.isEmpty() ? "feature/myers-diff" : targetRef;
                    if (!vfs.listBranches().containsKey(bName)) {
                        git.createBranch(bName);
                    }
                    git.checkout(bName);
                    out.append("Switched to branch '").append(bName).append("' at ").append(git.resolveHeadCommit());
                }
                case "cat_head" -> {
                    String headSha = targetRef.isEmpty() ? git.resolveHeadCommit() : targetRef;
                    out.append("$ git cat-file -p ").append(headSha).append("\n\n");
                    out.append(git.catFilePretty(headSha));
                }
                default -> { // "log"
                    List<GitEngine.CommitInfo> history = git.log();
                    for (GitEngine.CommitInfo ci : history) {
                        out.append("commit ").append(ci.sha1Hex()).append('\n');
                        out.append("tree   ").append(ci.treeHex()).append('\n');
                        if (ci.parentHex() != null) {
                            out.append("parent ").append(ci.parentHex()).append('\n');
                        }
                        out.append("Author: ").append(ci.authorLine()).append("\n\n    ")
                                .append(ci.message()).append("\n\n");
                    }
                }
            }

            Map<String, String> branches = vfs.listBranches();
            String headRaw = vfs.readHead();
            String headSha = git.resolveHeadCommit();

            StringBuilder resp = new StringBuilder();
            resp.append("{\"ok\":true");
            resp.append(",\"head\":");
            appendJsonString(headRaw, resp);
            resp.append(",\"head_sha\":");
            appendJsonString(headSha == null ? "" : headSha.substring(0, 10), resp);
            resp.append(",\"object_count\":").append(vfs.objectCount());
            resp.append(",\"branch_count\":").append(branches.size());
            resp.append(",\"output\":");
            appendJsonString(out.toString().trim(), resp);
            resp.append("}");
            return resp.toString();
        } catch (GitException ex) {
            StringBuilder resp = new StringBuilder();
            resp.append("{\"ok\":false,\"error\":");
            appendJsonString(ex.getMessage(), resp);
            resp.append("}");
            return resp.toString();
        }
    }

    public static String runCliDemo() {
        DemoEngine eng = new DemoEngine();
        eng.vfs.writeWorktreeFile("src/Main.java", "class Main {\n  int version = 2;\n  boolean ready = true;\n}\n".getBytes(StandardCharsets.UTF_8));
        String diff = eng.git.diffWorktreeAgainstHead();
        eng.git.addAll();
        String c2 = eng.git.commit("Release v2 with Myers diff", "Jinto Josan <jinto@jmjlabs.io>", eng.virtualEpoch + 300L);

        StringBuilder out = new StringBuilder();
        out.append("=== infra-git SHA-1 Merkle Object Store (blob/tree/commit) & Myers Diff ===\n\n");
        out.append("--- 1. Myers O(ND) Unified Diff Before Commit ---\n").append(diff).append("\n\n");
        out.append("--- 2. Commit Object (cat-file -p ").append(c2.substring(0, 10)).append(") ---\n")
                .append(eng.git.catFilePretty(c2)).append("\n");
        return out.toString();
    }

    private static String extractJsonString(String json, String key, String fallback) {
        if (json == null) {
            return fallback;
        }
        String needle = "\"" + key + "\"";
        int kPos = json.indexOf(needle);
        if (kPos < 0) {
            return fallback;
        }
        int colon = json.indexOf(':', kPos + needle.length());
        if (colon < 0) {
            return fallback;
        }
        int i = colon + 1;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) {
            i++;
        }
        if (i >= json.length() || json.charAt(i) != '"') {
            return fallback;
        }
        i++;
        StringBuilder sb = new StringBuilder();
        while (i < json.length()) {
            char c = json.charAt(i++);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\' && i < json.length()) {
                char esc = json.charAt(i++);
                switch (esc) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    default -> sb.append(esc);
                }
            } else {
                sb.append(c);
            }
        }
        return fallback;
    }

    private static void appendJsonString(String s, StringBuilder sb) {
        sb.append('"');
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> sb.append(c);
                }
            }
        }
        sb.append('"');
    }
}
