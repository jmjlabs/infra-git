package io.jmjlabs.git;

import java.util.List;
import java.util.Map;

public interface GitStorage {
    void init();

    boolean isInitialized();

    void writeLooseObject(String sha1Hex, byte[] uncompressedEnvelope);

    byte[] readLooseObject(String sha1Hex);

    boolean hasObject(String sha1Hex);

    String readHead();

    void writeHead(String headContent);

    String readRef(String refPath);

    void writeRef(String refPath, String sha1Hex);

    Map<String, String> listBranches();

    Map<String, String> readIndex();

    void writeIndex(Map<String, String> pathToSha1);

    void writeWorktreeFile(String relPath, byte[] content);

    byte[] readWorktreeFile(String relPath);

    void deleteWorktreeFile(String relPath);

    List<String> listWorktreeFiles();
}
