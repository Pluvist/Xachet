// Xachet's build-time replacement for the PdfBox-Android 2.0.27.0 resource loader.
// Keep its public API and delegate all non-CMap reads directly to AssetManager.
package com.tom_roush.pdfbox.android;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

public class PDFBoxResourceLoader {
    static final String CMAPS = "com/tom_roush/fontbox/resources/cmap/";
    private static final String ARCHIVE = "com/tom_roush/fontbox/resources/cmaps";
    private static AssetManager assets;

    public static void init(Context context) {
        assets = context.getApplicationContext().getAssets();
    }

    public static boolean isReady() {
        return assets != null;
    }

    public static InputStream getStream(String name) throws IOException {
        if (!isReady()) {
            Log.e("PdfBox-Android", "PDFBoxResourceLoader is not initialized, call PDFBoxResourceLoader.init() before use");
        }
        if (!name.startsWith(CMAPS)) return assets.open(name);
        String map = name.substring(CMAPS.length());
        return openMap(assets.open(archiveFor(map), AssetManager.ACCESS_STREAMING), map);
    }

    // Large maps get independent ZIP streams so a late lookup needn't inflate the
    // preceding megabyte. Never use a name supplied by a PDF as an asset path.
    // The index still matches the complete name, including on a hash collision.
    static String archiveFor(String name) {
        if (name.endsWith("-UCS2") || name.equals("GBK2K-H")
                || (name.startsWith("Uni") && name.endsWith("-H"))) {
            return ARCHIVE + "-" + Integer.toHexString(name.hashCode()) + ".bin";
        }
        return ARCHIVE + ".bin";
    }

    // Only allocate the selected map. The archive is trusted APK data, never PDF input.
    static InputStream openMap(InputStream archive, String name) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(archive))) {
            int count = in.readUnsignedShort();
            for (int i = 0; i < count; i++) {
                String entry = in.readUTF();
                int offset = in.readInt();
                int size = in.readInt();
                if (!entry.equals(name)) continue;
                if (in.skipBytes(offset) != offset) throw new IOException("Truncated CMap archive");
                byte[] data = new byte[size];
                in.readFully(data);
                return new ByteArrayInputStream(decode(data));
            }
            throw new FileNotFoundException(CMAPS + name);
        }
    }

    // The literal ASCII stream contains one high-bit marker per encoded row.
    // Separate the low/high byte columns so APK deflate can compress repeated deltas.
    static final int HEX = 1, RANGE = 2, EXTRA_SPACE = 4, UPPER = 8;

    private static byte[] decode(byte[] data) throws IOException {
        DataInputStream header = new DataInputStream(new ByteArrayInputStream(data));
        byte[] text = new byte[header.readInt()];
        int rows = header.readInt();
        int src = 12 + header.readInt();
        int dst = src + rows * 2;
        int spans = dst + rows * 2;
        int source = 0, target = 0, p = 0;
        for (int i = 12, end = src; i < end; i++) {
            int token = data[i];
            if (token >= 0) {
                text[p++] = (byte) token;
                continue;
            }
            source = (source + (data[src] & 255) + (data[src + rows] << 8)) & 65535;
            target = (target + (data[dst] & 255) + (data[dst + rows] << 8)) & 65535;
            src++;
            dst++;
            int letters = (token & UPPER) != 0 ? 'A' : 'a';
            p = hex(text, p, source, letters);
            text[p++] = ' ';
            int span = 0;
            if ((token & RANGE) != 0) {
                span = data[spans++] & 255;
                source += span;
                p = hex(text, p, source, letters);
                text[p++] = ' ';
            }
            if ((token & EXTRA_SPACE) != 0) text[p++] = ' ';
            if ((token & HEX) != 0) {
                p = hex(text, p, target, letters);
            } else {
                int start = p;
                for (int n = target; n >= 10; n /= 10) p++;
                int n = target;
                for (int j = p++; j >= start; j--, n /= 10) text[j] = (byte) ('0' + n % 10);
            }
            target += span;
            text[p++] = '\n';
        }
        if (p != text.length || spans != data.length) throw new IOException("Invalid CMap archive");
        return text;
    }

    private static int hex(byte[] text, int p, int n, int letters) {
        text[p++] = '<';
        for (int shift = 12; shift >= 0; shift -= 4) {
            int digit = (n >> shift) & 15;
            text[p++] = (byte) (digit < 10 ? '0' + digit : letters + digit - 10);
        }
        text[p++] = '>';
        return p;
    }
}
