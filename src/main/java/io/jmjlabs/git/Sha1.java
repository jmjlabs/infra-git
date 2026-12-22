package io.jmjlabs.git;

public final class Sha1 {
    private Sha1() {}

    public static byte[] digest(byte[] message) {
        int msgLen = message.length;
        int numBlocks = ((msgLen + 8) >>> 6) + 1;
        int totalLen = numBlocks << 6;
        byte[] padded = new byte[totalLen];
        System.arraycopy(message, 0, padded, 0, msgLen);
        padded[msgLen] = (byte) 0x80;

        long bitLen = (long) msgLen << 3;
        for (int i = 0; i < 8; i++) {
            padded[totalLen - 1 - i] = (byte) (bitLen >>> (i * 8));
        }

        int h0 = 0x67452301;
        int h1 = 0xEFCDAB89;
        int h2 = 0x98BADCFE;
        int h3 = 0x10325476;
        int h4 = 0xC3D2E1F0;
        int[] w = new int[80];

        for (int blk = 0; blk < numBlocks; blk++) {
            int base = blk << 6;
            for (int i = 0; i < 16; i++) {
                int off = base + (i << 2);
                w[i] = ((padded[off] & 0xFF) << 24)
                        | ((padded[off + 1] & 0xFF) << 16)
                        | ((padded[off + 2] & 0xFF) << 8)
                        | (padded[off + 3] & 0xFF);
            }
            for (int i = 16; i < 80; i++) {
                w[i] = Integer.rotateLeft(w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16], 1);
            }

            int a = h0;
            int b = h1;
            int c = h2;
            int d = h3;
            int e = h4;

            for (int i = 0; i < 80; i++) {
                int f;
                int k;
                if (i < 20) {
                    f = (b & c) | ((~b) & d);
                    k = 0x5A827999;
                } else if (i < 40) {
                    f = b ^ c ^ d;
                    k = 0x6ED9EBA1;
                } else if (i < 60) {
                    f = (b & c) | (b & d) | (c & d);
                    k = 0x8F1BBCDC;
                } else {
                    f = b ^ c ^ d;
                    k = 0xCA62C1D6;
                }
                int temp = Integer.rotateLeft(a, 5) + f + e + k + w[i];
                e = d;
                d = c;
                c = Integer.rotateLeft(b, 30);
                b = a;
                a = temp;
            }

            h0 += a;
            h1 += b;
            h2 += c;
            h3 += d;
            h4 += e;
        }

        byte[] out = new byte[20];
        putBe32(out, 0, h0);
        putBe32(out, 4, h1);
        putBe32(out, 8, h2);
        putBe32(out, 12, h3);
        putBe32(out, 16, h4);
        return out;
    }

    public static String toHex(byte[] raw20) {
        char[] hex = new char[raw20.length * 2];
        for (int i = 0; i < raw20.length; i++) {
            int b = raw20[i] & 0xFF;
            hex[i * 2] = Character.forDigit(b >>> 4, 16);
            hex[i * 2 + 1] = Character.forDigit(b & 0x0F, 16);
        }
        return new String(hex);
    }

    public static byte[] fromHex(String hex40) {
        if (hex40 == null || hex40.length() != 40) {
            throw new GitException("Expected 40-char SHA-1 hex, got: " + hex40);
        }
        byte[] out = new byte[20];
        for (int i = 0; i < 20; i++) {
            int hi = Character.digit(hex40.charAt(i * 2), 16);
            int lo = Character.digit(hex40.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new GitException("Invalid hex digit in SHA-1: " + hex40);
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static void putBe32(byte[] dst, int off, int val) {
        dst[off] = (byte) (val >>> 24);
        dst[off + 1] = (byte) (val >>> 16);
        dst[off + 2] = (byte) (val >>> 8);
        dst[off + 3] = (byte) val;
    }
}
