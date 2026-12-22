package io.jmjlabs.git;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MyersDiff {
    private MyersDiff() {}

    public enum EditKind {
        EQUAL,
        INSERT,
        DELETE
    }

    public record EditLine(EditKind kind, String text) {}

    // Classic Eugene Myers O(ND) shortest-edit-script line diff
    public static List<EditLine> diffLines(String beforeText, String afterText) {
        String[] a = splitLines(beforeText);
        String[] b = splitLines(afterText);
        int n = a.length;
        int m = b.length;
        int max = n + m;
        if (max == 0) {
            return List.of();
        }

        int offset = max;
        int[] v = new int[2 * max + 1];
        List<int[]> trace = new ArrayList<>();

        int finalD = -1;
        outer:
        for (int d = 0; d <= max; d++) {
            trace.add(v.clone());
            for (int k = -d; k <= d; k += 2) {
                int x;
                if (k == -d || (k != d && v[offset + k - 1] < v[offset + k + 1])) {
                    x = v[offset + k + 1];
                } else {
                    x = v[offset + k - 1] + 1;
                }
                int y = x - k;
                while (x < n && y < m && a[x].equals(b[y])) {
                    x++;
                    y++;
                }
                v[offset + k] = x;
                if (x >= n && y >= m) {
                    finalD = d;
                    break outer;
                }
            }
        }

        List<EditLine> reversed = new ArrayList<>();
        int x = n;
        int y = m;
        for (int d = finalD; d > 0; d--) {
            int[] vPrev = trace.get(d);
            int k = x - y;
            int prevK;
            if (k == -d || (k != d && vPrev[offset + k - 1] < vPrev[offset + k + 1])) {
                prevK = k + 1;
            } else {
                prevK = k - 1;
            }
            int prevX = vPrev[offset + prevK];
            int prevY = prevX - prevK;

            while (x > prevX && y > prevY) {
                reversed.add(new EditLine(EditKind.EQUAL, a[x - 1]));
                x--;
                y--;
            }
            if (x == prevX) {
                reversed.add(new EditLine(EditKind.INSERT, b[y - 1]));
                y--;
            } else {
                reversed.add(new EditLine(EditKind.DELETE, a[x - 1]));
                x--;
            }
        }
        while (x > 0 && y > 0) {
            reversed.add(new EditLine(EditKind.EQUAL, a[x - 1]));
            x--;
            y--;
        }

        Collections.reverse(reversed);
        return reversed;
    }

    public static String formatUnified(String fileLabel, String beforeText, String afterText) {
        List<EditLine> edits = diffLines(beforeText, afterText);
        boolean anyChange = false;
        for (EditLine e : edits) {
            if (e.kind() != EditKind.EQUAL) {
                anyChange = true;
                break;
            }
        }
        if (!anyChange) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("--- a/").append(fileLabel).append('\n');
        sb.append("+++ b/").append(fileLabel).append('\n');
        for (EditLine e : edits) {
            switch (e.kind()) {
                case EQUAL -> sb.append("  ").append(e.text()).append('\n');
                case DELETE -> sb.append("- ").append(e.text()).append('\n');
                case INSERT -> sb.append("+ ").append(e.text()).append('\n');
            }
        }
        return sb.toString().stripTrailing();
    }

    private static String[] splitLines(String s) {
        if (s == null || s.isEmpty()) {
            return new String[0];
        }
        String norm = s.replace("\r\n", "\n");
        if (norm.endsWith("\n")) {
            norm = norm.substring(0, norm.length() - 1);
        }
        return norm.isEmpty() ? new String[0] : norm.split("\n", -1);
    }
}
