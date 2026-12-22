package io.jmjlabs.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jmjlabs.git.demo.DemoEngine;
import io.jmjlabs.git.disk.DiskGitStorage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitEngineTest {

    @Test
    void matchesOfficialGitBlobSha1AndHandlesBranchCheckoutAndMyersDiffOnRealDisk(@TempDir Path tmp) throws Exception {
        DiskGitStorage disk = new DiskGitStorage(tmp);
        GitEngine git = new GitEngine(disk);
        git.init();

        // Official Git SHA-1 vector: `printf "what is up, doc?" | git hash-object --stdin`
        // -> bd9dbf5aae1a3862dd1526723246b20206e5fc37
        String blobSha = git.hashObject("blob", "what is up, doc?".getBytes(StandardCharsets.UTF_8), true);
        assertEquals("bd9dbf5aae1a3862dd1526723246b20206e5fc37", blobSha);
        assertTrue(Files.exists(tmp.resolve(".git/objects/bd/9dbf5aae1a3862dd1526723246b20206e5fc37")));

        // Stage nested directory files, commit v1 on main, branch feature, modify, diff, commit v2, checkout main!
        disk.writeWorktreeFile("README.md", "line1\nline2\n".getBytes(StandardCharsets.UTF_8));
        disk.writeWorktreeFile("pkg/Core.java", "class Core {}\n".getBytes(StandardCharsets.UTF_8));
        git.addAll();
        String c1 = git.commit("v1 initial", "Jinto <jinto@jmjlabs.io>", 1_700_000_000L);

        git.createBranch("feature");
        git.checkout("feature");
        disk.writeWorktreeFile("README.md", "line1\nline2-modified\nline3\n".getBytes(StandardCharsets.UTF_8));

        String diff = git.diffWorktreeAgainstHead();
        assertTrue(diff.contains("- line2") && diff.contains("+ line2-modified") && diff.contains("+ line3"), diff);

        git.addAll();
        String c2 = git.commit("v2 feature", "Jinto <jinto@jmjlabs.io>", 1_700_000_100L);
        List<GitEngine.CommitInfo> featureLog = git.log();
        assertEquals(2, featureLog.size());
        assertEquals(c2, featureLog.get(0).sha1Hex());
        assertEquals(c1, featureLog.get(0).parentHex());

        // Checkout main restores original v1 README.md content on disk!
        git.checkout("main");
        assertEquals("line1\nline2\n", Files.readString(tmp.resolve("README.md"), StandardCharsets.UTF_8));
    }

    @Test
    void demoEngineExecutesDiffCommitAndInspection() {
        DemoEngine eng = new DemoEngine();
        String diffResp = eng.dispatchJson("{\"action\":\"write_diff\",\"file_path\":\"src/Main.java\",\"content\":\"class Main {}\\n\"}");
        assertTrue(diffResp.contains("\"ok\":true"));
        assertTrue(DemoEngine.runCliDemo().contains("Myers O(ND)"));
    }
}
