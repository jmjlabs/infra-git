package io.jmjlabs.git.disk;

import io.jmjlabs.git.GitException;
import io.jmjlabs.git.GitStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

public final class DiskGitStorage implements GitStorage {
    private final Path workDir;
    private final Path gitDir;

    public DiskGitStorage(Path workDir) {
        this.workDir = workDir;
        this.gitDir = workDir.resolve(".git");
    }

    @Override
    public void init() {
        try {
            Files.createDirectories(gitDir.resolve("objects"));
            Files.createDirectories(gitDir.resolve("refs/heads"));
            Path headFile = gitDir.resolve("HEAD");
            if (!Files.exists(headFile)) {
                Files.writeString(headFile, "ref: refs/heads/main\n", StandardCharsets.UTF_8);
            }
        } catch (IOException ex) {
            throw new GitException("Failed initializing .git directory", ex);
        }
    }

    @Override
    public boolean isInitialized() {
        return Files.isDirectory(gitDir.resolve("objects")) && Files.exists(gitDir.resolve("HEAD"));
    }

    private Path objectPath(String sha1Hex) {
        return gitDir.resolve("objects").resolve(sha1Hex.substring(0, 2)).resolve(sha1Hex.substring(2));
    }

    @Override
    public void writeLooseObject(String sha1Hex, byte[] uncompressedEnvelope) {
        Path dst = objectPath(sha1Hex);
        try {
            Files.createDirectories(dst.getParent());
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (DeflaterOutputStream dos = new DeflaterOutputStream(bos)) {
                dos.write(uncompressedEnvelope);
            }
            Files.write(dst, bos.toByteArray());
        } catch (IOException ex) {
            throw new GitException("Failed writing zlib Git object " + sha1Hex, ex);
        }
    }

    @Override
    public byte[] readLooseObject(String sha1Hex) {
        Path src = objectPath(sha1Hex);
        if (!Files.exists(src)) {
            throw new GitException("Loose object not found: " + sha1Hex);
        }
        try (InflaterInputStream iis = new InflaterInputStream(new ByteArrayInputStream(Files.readAllBytes(src)))) {
            return iis.readAllBytes();
        } catch (IOException ex) {
            throw new GitException("Failed inflating zlib Git object " + sha1Hex, ex);
        }
    }

    @Override
    public boolean hasObject(String sha1Hex) {
        return Files.exists(objectPath(sha1Hex));
    }

    @Override
    public String readHead() {
        try {
            return Files.readString(gitDir.resolve("HEAD"), StandardCharsets.UTF_8).trim();
        } catch (IOException ex) {
            throw new GitException("Failed reading .git/HEAD", ex);
        }
    }

    @Override
    public void writeHead(String headContent) {
        try {
            Files.writeString(gitDir.resolve("HEAD"), headContent.trim() + "\n", StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new GitException("Failed writing .git/HEAD", ex);
        }
    }

    @Override
    public String readRef(String refPath) {
        Path p = gitDir.resolve(refPath);
        if (!Files.exists(p)) {
            return null;
        }
        try {
            return Files.readString(p, StandardCharsets.UTF_8).trim();
        } catch (IOException ex) {
            throw new GitException("Failed reading ref " + refPath, ex);
        }
    }

    @Override
    public void writeRef(String refPath, String sha1Hex) {
        Path p = gitDir.resolve(refPath);
        try {
            Files.createDirectories(p.getParent());
            Files.writeString(p, sha1Hex.trim() + "\n", StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new GitException("Failed writing ref " + refPath, ex);
        }
    }

    @Override
    public Map<String, String> listBranches() {
        Path heads = gitDir.resolve("refs/heads");
        Map<String, String> out = new LinkedHashMap<>();
        if (!Files.isDirectory(heads)) {
            return out;
        }
        try (Stream<Path> walk = Files.walk(heads)) {
            walk.filter(Files::isRegularFile).sorted().forEach(p -> {
                String name = heads.relativize(p).toString().replace('\\', '/');
                try {
                    out.put(name, Files.readString(p, StandardCharsets.UTF_8).trim());
                } catch (IOException ignored) {
                    // ignore unreadable ref
                }
            });
        } catch (IOException ex) {
            throw new GitException("Failed listing branches", ex);
        }
        return out;
    }

    @Override
    public Map<String, String> readIndex() {
        Path idxFile = gitDir.resolve("jmj-index");
        Map<String, String> out = new LinkedHashMap<>();
        if (!Files.exists(idxFile)) {
            return out;
        }
        try {
            for (String ln : Files.readAllLines(idxFile, StandardCharsets.UTF_8)) {
                int tab = ln.indexOf('\t');
                if (tab == 40) {
                    out.put(ln.substring(41), ln.substring(0, 40));
                }
            }
        } catch (IOException ex) {
            throw new GitException("Failed reading staging index", ex);
        }
        return out;
    }

    @Override
    public void writeIndex(Map<String, String> pathToSha1) {
        Path idxFile = gitDir.resolve("jmj-index");
        StringBuilder sb = new StringBuilder();
        List<String> keys = new ArrayList<>(pathToSha1.keySet());
        Collections.sort(keys);
        for (String k : keys) {
            sb.append(pathToSha1.get(k)).append('\t').append(k).append('\n');
        }
        try {
            Files.writeString(idxFile, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new GitException("Failed writing staging index", ex);
        }
    }

    @Override
    public void writeWorktreeFile(String relPath, byte[] content) {
        Path dst = workDir.resolve(relPath);
        try {
            if (dst.getParent() != null) {
                Files.createDirectories(dst.getParent());
            }
            Files.write(dst, content);
        } catch (IOException ex) {
            throw new GitException("Failed writing worktree file " + relPath, ex);
        }
    }

    @Override
    public byte[] readWorktreeFile(String relPath) {
        try {
            return Files.readAllBytes(workDir.resolve(relPath));
        } catch (IOException ex) {
            throw new GitException("Failed reading worktree file " + relPath, ex);
        }
    }

    @Override
    public void deleteWorktreeFile(String relPath) {
        try {
            Files.deleteIfExists(workDir.resolve(relPath));
        } catch (IOException ex) {
            throw new GitException("Failed deleting worktree file " + relPath, ex);
        }
    }

    @Override
    public List<String> listWorktreeFiles() {
        List<String> out = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(workDir)) {
            walk.filter(Files::isRegularFile).forEach(p -> {
                String rel = workDir.relativize(p).toString().replace('\\', '/');
                if (!rel.equals(".git") && !rel.startsWith(".git/")) {
                    out.add(rel);
                }
            });
        } catch (IOException ex) {
            throw new GitException("Failed listing worktree files", ex);
        }
        Collections.sort(out);
        return out;
    }
}
