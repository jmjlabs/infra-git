package io.jmjlabs.git;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MemoryGitStorage implements GitStorage {
    private boolean initialized;
    private String head = "ref: refs/heads/main";
    private final Map<String, byte[]> objects = new LinkedHashMap<>();
    private final Map<String, String> refs = new LinkedHashMap<>();
    private final Map<String, String> index = new LinkedHashMap<>();
    private final Map<String, byte[]> worktree = new LinkedHashMap<>();

    @Override
    public void init() {
        this.initialized = true;
        this.head = "ref: refs/heads/main";
    }

    @Override
    public boolean isInitialized() {
        return initialized;
    }

    @Override
    public void writeLooseObject(String sha1Hex, byte[] uncompressedEnvelope) {
        objects.put(sha1Hex, uncompressedEnvelope.clone());
    }

    @Override
    public byte[] readLooseObject(String sha1Hex) {
        byte[] raw = objects.get(sha1Hex);
        if (raw == null) {
            throw new GitException("Object not found: " + sha1Hex);
        }
        return raw.clone();
    }

    @Override
    public boolean hasObject(String sha1Hex) {
        return objects.containsKey(sha1Hex);
    }

    @Override
    public String readHead() {
        return head;
    }

    @Override
    public void writeHead(String headContent) {
        this.head = headContent.trim();
    }

    @Override
    public String readRef(String refPath) {
        return refs.get(refPath);
    }

    @Override
    public void writeRef(String refPath, String sha1Hex) {
        refs.put(refPath, sha1Hex);
    }

    @Override
    public Map<String, String> listBranches() {
        Map<String, String> out = new LinkedHashMap<>();
        String prefix = "refs/heads/";
        for (var e : refs.entrySet()) {
            if (e.getKey().startsWith(prefix)) {
                out.put(e.getKey().substring(prefix.length()), e.getValue());
            }
        }
        return out;
    }

    @Override
    public Map<String, String> readIndex() {
        return new LinkedHashMap<>(index);
    }

    @Override
    public void writeIndex(Map<String, String> pathToSha1) {
        index.clear();
        List<String> sortedKeys = new ArrayList<>(pathToSha1.keySet());
        Collections.sort(sortedKeys);
        for (String k : sortedKeys) {
            index.put(k, pathToSha1.get(k));
        }
    }

    @Override
    public void writeWorktreeFile(String relPath, byte[] content) {
        worktree.put(normalizeRel(relPath), content.clone());
    }

    @Override
    public byte[] readWorktreeFile(String relPath) {
        byte[] b = worktree.get(normalizeRel(relPath));
        if (b == null) {
            throw new GitException("Worktree file not found: " + relPath);
        }
        return b.clone();
    }

    @Override
    public void deleteWorktreeFile(String relPath) {
        worktree.remove(normalizeRel(relPath));
    }

    @Override
    public List<String> listWorktreeFiles() {
        List<String> ks = new ArrayList<>(worktree.keySet());
        Collections.sort(ks);
        return ks;
    }

    public int objectCount() {
        return objects.size();
    }

    private static String normalizeRel(String p) {
        String s = p.replace('\\', '/').trim();
        while (s.startsWith("/")) {
            s = s.substring(1);
        }
        return s;
    }
}
