# infra-git

Zero-dependency content-addressable Git object database, Merkle DAG revision engine, and Eugene Myers $O(ND)$ unified line-diff implementation in Java 25 LTS with native `.git/objects/` zlib compatibility and a TeaVM AOT browser playground.

## System Intention & Functional Specification

`infra-git` implements both low-level Git plumbing and everyday porcelain workflows directly over standard Git object framing:

- **Canonical Git SHA-1 Object Framing & Zlib Layout:** Formats `blob <len>\0...`, binary `tree <len>\0(<mode> <name>\0<20-byte-raw-sha1>)*` (sorted using Git's directory-trailing-slash comparator), and `commit` envelopes hashed with a pure-Java FIPS 180-4 SHA-1 implementation and persisted on disk in `.git/objects/<xx>/<38-hex>` zlib streams.
- **Plumbing & Porcelain Operations:** Supports `init`, `hash-object [-w]`, `cat-file (-p | -t | -s)`, `add`, recursive nested `write-tree`, `commit -m`, `branch`, `checkout` (reconciling working-tree files and `HEAD` symbolic refs), and `log` parent-chain traversal.
- **Eugene Myers $O(ND)$ Shortest-Edit-Script Diff:** Computes minimal line-level edit scripts (`diff`) between `HEAD` commit trees and working-tree buffers without quadratic $O(N \cdot M)$ LCS table allocation.

## Architecture & Data Flow

```text
  Working Tree Files
          |
          | (add / hash-object -w)
          v
 +-------------------+     (write-tree)     +-------------------+
 | Blob Objects      |--------------------->| Recursive Binary  |
 | blob <len>\0<raw> |                      | Tree Objects      |
 +-------------------+                      +---------+---------+
                                                      |
                                             (commit / refs/heads)
                                                      v
 +-------------------+     (Myers O(ND))    +-------------------+
 | Unified Line Diff |<---------------------| Commit DAG & HEAD |
 +-------------------+                      +-------------------+
```

## Module Responsibilities

| Module / File | Responsibility |
| :--- | :--- |
| `GitException.java` | Missing object, corrupt binary tree header, or repository state exception. |
| `Sha1.java` | Pure-Java FIPS 180-4 160-bit SHA-1 digest and 20-byte raw <-> 40-char hex converter. |
| `GitStorage.java` / `MemoryGitStorage.java` | Pluggable storage interface and in-memory VFS backing tests, `--demo`, and TeaVM. |
| `disk/DiskGitStorage.java` | Real `.git/` filesystem driver compressing loose objects with `DeflaterOutputStream` / `InflaterInputStream`. |
| `MyersDiff.java` | Eugene Myers $O(ND)$ forward-edit-graph solver and unified `--- a/ +++ b/` patch formatter. |
| `GitEngine.java` | Core `init`, `hashObject`, `catFilePretty`, recursive `writeTree`, `commit`, `branch`, `checkout`, `log`, and `diff`. |
| `demo/DemoEngine.java` | Interactive virtual Git workspace shared by `--demo` and TeaVM. |
| `src/teavm/java/.../WebBridge.java` | TeaVM `@JSFunctor` bridge exporting `window.jmjDemoDispatch`. |
| `cli/Main.java` | CLI dispatcher supporting plumbing and porcelain subcommands plus `--demo`. |

## Design Decisions & Trade-offs

- **Binary 20-Byte SHA-1 Inside `tree` Objects:** Unlike `commit` objects which store 40-character ASCII hex hashes, native Git `tree` objects pack raw 20-byte binary SHA-1 digests immediately after each `<mode> <filename>\0` entry (with directory mode formatted as `"40000"`, without a leading zero). Following the exact binary wire layout makes `.git/objects/` written by `infra-git` readable by upstream `git`.
- **Canonical Directory Trailing-Slash Tree Sort:** Git sorts tree entries as if directory names (`mode 40000`) had a trailing `'/'` (`"foo/"` vs. `"foo-bar"`). Replicating this exact comparator produces bit-identical tree hashes on nested directories.

## Time & Space Complexity

*Note: Complexity reflects file payload size $B$, staged file count $F$, commit history depth $H$, and Myers diff line counts $N, M$ with edit distance $D$.*

| Operation | Time Complexity | Space Complexity |
| :--- | :--- | :--- |
| `hash-object` (SHA-1 + Zlib) | $O(B)$ | $O(B)$ |
| Recursive `write-tree` ($F$ paths) | $O(F \log F)$ | $O(F)$ tree buffers |
| `log` Traversal ($H$ commits) | $O(H)$ object reads | $O(H)$ `CommitInfo` list |
| Myers Line Diff ($D$ edits) | $O((N + M) \cdot D)$ | $O(D \cdot (N + M))$ edit trace |

## Edge Cases Handled

- **Official Git Hash Vector Compatibility:** Verified against upstream Git's canonical test vector (`"what is up, doc?"` -> `bd9dbf5aae1a3862dd1526723246b20206e5fc37`).
- **Stale File Removal on `checkout`:** Switching from a feature branch back to `main` removes working-tree files that were added only on the feature branch so workspace state matches the target tree cleanly.
- **Detached `HEAD` vs. Symbolic Branch `HEAD`:** Supports both symbolic `ref: refs/heads/<branch>` updates on commit and direct 40-char detached commit checkouts.

## Usage & Verification Commands

```bash
# Compile with strict warnings, run JUnit 5 suite, and build executable JAR
make lint
make test
make build

# Run self-contained CLI Merkle DAG & Myers diff walkthrough
make demo

# Build static GitHub Pages TeaVM playground (./dist)
make build-pages

# Initialize, stage, commit, and inspect a local repository
java -jar target/infra-git.jar init
java -jar target/infra-git.jar add .
java -jar target/infra-git.jar commit -m "Initial commit"
java -jar target/infra-git.jar log
```

## Key Engineering Learnings

- **Mode `"40000"` vs. `"040000"` in Git Trees:** On disk inside a binary `tree` object, Git writes directory modes as 5 ASCII bytes `"40000"` (no leading zero), whereas `git cat-file -p` pretty-prints it padded to 6 characters `"040000"`; conflating the two alters every parent tree and commit SHA-1.
- **Myers Diagonal $k = x - y$ Greedy Snakes:** Advancing along zero-cost diagonal "snakes" (`a[x].equals(b[y])`) inside each $d$-step iteration allows Myers' algorithm to finish in near-linear time when two source versions share most lines.
