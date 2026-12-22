package io.jmjlabs.git;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class GitEngine {
    public record ParsedObject(String type, byte[] body) {}

    public record TreeEntry(String mode, String name, String sha1Hex) {
        public boolean isDir() {
            return "40000".equals(mode);
        }
    }

    public record CommitInfo(
            String sha1Hex,
            String treeHex,
            String parentHex,
            String authorLine,
            String message
    ) {}

    private final GitStorage storage;

    public GitEngine(GitStorage storage) {
        this.storage = storage;
    }

    public void init() {
        storage.init();
    }

    public String hashObject(String type, byte[] payload, boolean write) {
        requireInit();
        byte[] hdr = (type + " " + payload.length + "\0").getBytes(StandardCharsets.US_ASCII);
        byte[] envelope = new byte[hdr.length + payload.length];
        System.arraycopy(hdr, 0, envelope, 0, hdr.length);
        System.arraycopy(payload, 0, envelope, hdr.length, payload.length);

        String hex = Sha1.toHex(Sha1.digest(envelope));
        if (write && !storage.hasObject(hex)) {
            storage.writeLooseObject(hex, envelope);
        }
        return hex;
    }

    public ParsedObject readObject(String sha1Hex) {
        requireInit();
        byte[] raw = storage.readLooseObject(sha1Hex);
        int nul = -1;
        for (int i = 0; i < raw.length; i++) {
            if (raw[i] == 0) {
                nul = i;
                break;
            }
        }
        if (nul <= 0) {
            throw new GitException("Corrupt Git object header for " + sha1Hex);
        }
        String header = new String(raw, 0, nul, StandardCharsets.US_ASCII);
        int sp = header.indexOf(' ');
        if (sp <= 0) {
            throw new GitException("Malformed Git object type/size header");
        }
        String type = header.substring(0, sp);
        byte[] body = new byte[raw.length - nul - 1];
        System.arraycopy(raw, nul + 1, body, 0, body.length);
        return new ParsedObject(type, body);
    }

    public String catFilePretty(String sha1Hex) {
        ParsedObject obj = readObject(sha1Hex);
        if ("tree".equals(obj.type())) {
            List<TreeEntry> entries = parseTreeBody(obj.body());
            StringBuilder sb = new StringBuilder();
            for (TreeEntry te : entries) {
                String paddedMode = "40000".equals(te.mode()) ? "040000" : te.mode();
                String kind = te.isDir() ? "tree" : "blob";
                sb.append(paddedMode).append(' ').append(kind).append(' ')
                        .append(te.sha1Hex()).append('\t').append(te.name()).append('\n');
            }
            return sb.toString().stripTrailing();
        }
        return new String(obj.body(), StandardCharsets.UTF_8);
    }

    public void add(String relPath) {
        requireInit();
        byte[] content = storage.readWorktreeFile(relPath);
        String blobHex = hashObject("blob", content, true);
        Map<String, String> idx = storage.readIndex();
        idx.put(normalizePath(relPath), blobHex);
        storage.writeIndex(idx);
    }

    public void addAll() {
        requireInit();
        Map<String, String> idx = new LinkedHashMap<>();
        for (String path : storage.listWorktreeFiles()) {
            byte[] content = storage.readWorktreeFile(path);
            String blobHex = hashObject("blob", content, true);
            idx.put(path, blobHex);
        }
        storage.writeIndex(idx);
    }

    // Recursively builds nested Git binary tree objects from the flat index map!
    public String writeTree() {
        requireInit();
        return writeSubtree(storage.readIndex());
    }

    private String writeSubtree(Map<String, String> scopedEntries) {
        Map<String, String> directFiles = new LinkedHashMap<>();
        Map<String, Map<String, String>> subDirs = new LinkedHashMap<>();

        for (var kv : scopedEntries.entrySet()) {
            String path = kv.getKey();
            int slash = path.indexOf('/');
            if (slash < 0) {
                directFiles.put(path, kv.getValue());
            } else {
                String dir = path.substring(0, slash);
                String rest = path.substring(slash + 1);
                subDirs.computeIfAbsent(dir, ignored -> new LinkedHashMap<>()).put(rest, kv.getValue());
            }
        }

        List<TreeEntry> entries = new ArrayList<>();
        for (var f : directFiles.entrySet()) {
            entries.add(new TreeEntry("100644", f.getKey(), f.getValue()));
        }
        for (var d : subDirs.entrySet()) {
            String subHash = writeSubtree(d.getValue());
            entries.add(new TreeEntry("40000", d.getKey(), subHash));
        }

        // Canonical Git tree sort: directory names sort as if suffixed with '/'!
        entries.sort((a, b) -> {
            String ka = a.isDir() ? (a.name() + "/") : a.name();
            String kb = b.isDir() ? (b.name() + "/") : b.name();
            return ka.compareTo(kb);
        });

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        for (TreeEntry te : entries) {
            byte[] prefix = (te.mode() + " " + te.name() + "\0").getBytes(StandardCharsets.UTF_8);
            byte[] rawSha = Sha1.fromHex(te.sha1Hex());
            bos.write(prefix, 0, prefix.length);
            bos.write(rawSha, 0, 20);
        }
        return hashObject("tree", bos.toByteArray(), true);
    }

    public static List<TreeEntry> parseTreeBody(byte[] body) {
        List<TreeEntry> out = new ArrayList<>();
        int pos = 0;
        while (pos < body.length) {
            int sp = pos;
            while (sp < body.length && body[sp] != ' ') {
                sp++;
            }
            int nul = sp + 1;
            while (nul < body.length && body[nul] != 0) {
                nul++;
            }
            if (nul + 21 > body.length) {
                throw new GitException("Truncated binary tree entry");
            }
            String mode = new String(body, pos, sp - pos, StandardCharsets.US_ASCII);
            String name = new String(body, sp + 1, nul - (sp + 1), StandardCharsets.UTF_8);
            byte[] sha = new byte[20];
            System.arraycopy(body, nul + 1, sha, 0, 20);
            out.add(new TreeEntry(mode, name, Sha1.toHex(sha)));
            pos = nul + 21;
        }
        return out;
    }

    public String commitTree(String treeHex, String parentHex, String author, long epochSec, String message) {
        requireInit();
        String who = (author == null || author.isEmpty()) ? "Jinto Josan <jinto@jmjlabs.io>" : author;
        String stamp = who + " " + epochSec + " +0530";

        StringBuilder sb = new StringBuilder();
        sb.append("tree ").append(treeHex).append('\n');
        if (parentHex != null && !parentHex.isEmpty()) {
            sb.append("parent ").append(parentHex).append('\n');
        }
        sb.append("author ").append(stamp).append('\n');
        sb.append("committer ").append(stamp).append("\n\n");
        sb.append(message.trim()).append('\n');

        return hashObject("commit", sb.toString().getBytes(StandardCharsets.UTF_8), true);
    }

    public String commit(String message, String author, long epochSec) {
        requireInit();
        String treeHex = writeTree();
        String parentHex = resolveHeadCommit();
        String commitHex = commitTree(treeHex, parentHex, author, epochSec, message);

        String head = storage.readHead().trim();
        if (head.startsWith("ref: ")) {
            storage.writeRef(head.substring(5).trim(), commitHex);
        } else {
            storage.writeHead(commitHex);
        }
        return commitHex;
    }

    public void createBranch(String branchName) {
        requireInit();
        String headCommit = resolveHeadCommit();
        if (headCommit == null) {
            throw new GitException("Cannot create branch before initial commit");
        }
        storage.writeRef("refs/heads/" + branchName, headCommit);
    }

    public void checkout(String branchOrCommit) {
        requireInit();
        String refPath = "refs/heads/" + branchOrCommit;
        String targetCommit = storage.readRef(refPath);
        boolean isBranch = targetCommit != null;
        if (!isBranch) {
            if (!storage.hasObject(branchOrCommit)) {
                throw new GitException("Unknown branch or commit: " + branchOrCommit);
            }
            targetCommit = branchOrCommit;
        }

        CommitInfo ci = parseCommit(targetCommit);
        Map<String, String> targetFiles = flattenTree(ci.treeHex(), "");

        // Reconcile worktree files cleanly to match checked-out commit tree
        for (String existing : storage.listWorktreeFiles()) {
            if (!targetFiles.containsKey(existing)) {
                storage.deleteWorktreeFile(existing);
            }
        }
        for (var kv : targetFiles.entrySet()) {
            ParsedObject blob = readObject(kv.getValue());
            storage.writeWorktreeFile(kv.getKey(), blob.body());
        }
        storage.writeIndex(targetFiles);
        storage.writeHead(isBranch ? ("ref: " + refPath) : targetCommit);
    }

    public List<CommitInfo> log() {
        requireInit();
        List<CommitInfo> history = new ArrayList<>();
        String cur = resolveHeadCommit();
        while (cur != null && !cur.isEmpty()) {
            CommitInfo ci = parseCommit(cur);
            history.add(ci);
            cur = ci.parentHex();
        }
        return history;
    }

    public String diffWorktreeAgainstHead() {
        requireInit();
        Map<String, String> headFiles = new LinkedHashMap<>();
        String headCommit = resolveHeadCommit();
        if (headCommit != null) {
            headFiles = flattenTree(parseCommit(headCommit).treeHex(), "");
        }

        Set<String> allPaths = new LinkedHashSet<>(headFiles.keySet());
        allPaths.addAll(storage.listWorktreeFiles());
        List<String> sorted = new ArrayList<>(allPaths);
        Collections.sort(sorted);

        StringBuilder sb = new StringBuilder();
        for (String p : sorted) {
            String before = "";
            if (headFiles.containsKey(p)) {
                before = new String(readObject(headFiles.get(p)).body(), StandardCharsets.UTF_8);
            }
            String after = "";
            if (storage.listWorktreeFiles().contains(p)) {
                after = new String(storage.readWorktreeFile(p), StandardCharsets.UTF_8);
            }
            String patch = MyersDiff.formatUnified(p, before, after);
            if (!patch.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(patch);
            }
        }
        return sb.toString();
    }

    public String resolveHeadCommit() {
        String h = storage.readHead();
        if (h == null || h.isEmpty()) {
            return null;
        }
        String trimmed = h.trim();
        if (trimmed.startsWith("ref: ")) {
            return storage.readRef(trimmed.substring(5).trim());
        }
        return trimmed;
    }

    public CommitInfo parseCommit(String commitHex) {
        ParsedObject obj = readObject(commitHex);
        if (!"commit".equals(obj.type())) {
            throw new GitException("Object " + commitHex + " is a " + obj.type() + ", expected commit");
        }
        String text = new String(obj.body(), StandardCharsets.UTF_8);
        int blank = text.indexOf("\n\n");
        String hdrBlock = blank >= 0 ? text.substring(0, blank) : text;
        String msg = blank >= 0 ? text.substring(blank + 2).trim() : "";

        String tree = null;
        String parent = null;
        String author = "";
        for (String line : hdrBlock.split("\n")) {
            if (line.startsWith("tree ")) {
                tree = line.substring(5).trim();
            } else if (line.startsWith("parent ")) {
                parent = line.substring(7).trim();
            } else if (line.startsWith("author ")) {
                author = line.substring(7).trim();
            }
        }
        return new CommitInfo(commitHex, tree, parent, author, msg);
    }

    public Map<String, String> flattenTree(String treeHex, String prefix) {
        Map<String, String> out = new LinkedHashMap<>();
        ParsedObject obj = readObject(treeHex);
        for (TreeEntry te : parseTreeBody(obj.body())) {
            String full = prefix.isEmpty() ? te.name() : (prefix + "/" + te.name());
            if (te.isDir()) {
                out.putAll(flattenTree(te.sha1Hex(), full));
            } else {
                out.put(full, te.sha1Hex());
            }
        }
        return out;
    }

    private void requireInit() {
        if (!storage.isInitialized()) {
            throw new GitException("Not a git repository (run 'init' first)");
        }
    }

    private static String normalizePath(String p) {
        String s = p.replace('\\', '/').trim();
        while (s.startsWith("/")) {
            s = s.substring(1);
        }
        return s;
    }
}
