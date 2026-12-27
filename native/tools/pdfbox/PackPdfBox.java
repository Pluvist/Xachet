package com.tom_roush.pdfbox.android;

import static com.tom_roush.pdfbox.android.PDFBoxResourceLoader.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Build tool only. Use the exact runtime decoder to verify every entry before publishing the AAR. */
public final class PackPdfBox {
    private static final String SHA256 = "30277f879cfd571db2a137582c95516a0d4ea6778e945519bc58ca93d57d88c7";
    private static final String LOADER = "com/tom_roush/pdfbox/android/PDFBoxResourceLoader.class";
    private static final String PREFIX = "assets/" + CMAPS;
    private static final Pattern ROW = Pattern.compile(
        "(?m)^<([a-fA-F0-9]{4})> (?:<([a-fA-F0-9]{4})> )?( ?)(?:<([a-fA-F0-9]{4})>|([0-9]+))\n");

    public static void main(String[] args) throws Exception {
        byte[] original = Files.readAllBytes(Path.of(args[0]));
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(original));
        if (!SHA256.equals(digest)) throw new IOException("Recheck PdfBox-Android version and resource API: " + digest);
        // Common encodings first, so AssetManager can stop inflating the ZIP entry early.
        var first = Arrays.asList("Identity-H", "Identity-V", "Adobe-GB1-0", "Adobe-CNS1-1",
            "GBK-EUC-H", "GBKp-EUC-H", "ETen-B5-H");
        Map<String, byte[]> maps = new TreeMap<>(Comparator.<String>comparingInt(
            s -> first.contains(s) ? first.indexOf(s) : first.size()).thenComparing(Comparator.naturalOrder()));
        ByteArrayOutputStream aar = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(original));
             ZipOutputStream out = new ZipOutputStream(aar)) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null;) {
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                // The pinned AAR's reflective constructors are covered by app/proguard-rules.pro.
                if (name.equals("proguard.txt")) continue;
                byte[] data = in.readAllBytes();
                if (name.startsWith(PREFIX)) {
                    maps.put(name.substring(PREFIX.length()), data);
                } else {
                    put(out, name, name.equals("classes.jar") ? replaceLoader(data) : data);
                }
            }
            if (maps.size() != 92) throw new IOException("Unexpected CMap set");
            Map<String, Map<String, byte[]>> groups = new LinkedHashMap<>();
            maps.forEach((name, data) -> groups.computeIfAbsent(archiveFor(name),
                key -> new LinkedHashMap<>()).put(name, data));
            Map<String, byte[]> archives = new LinkedHashMap<>();
            for (var group : groups.entrySet()) {
                byte[] archive = archive(group.getValue());
                archives.put(group.getKey(), archive);
                put(out, "assets/" + group.getKey(), archive);
            }
            for (var map : maps.entrySet()) {
                byte[] archive = archives.get(archiveFor(map.getKey()));
                byte[] decoded = openMap(new ByteArrayInputStream(archive), map.getKey()).readAllBytes();
                if (!Arrays.equals(decoded, map.getValue())) throw new IOException("CMap mismatch: " + map.getKey());
            }
        }
        Path output = Path.of(args[1]).toAbsolutePath();
        Files.createDirectories(output.getParent());
        Files.write(output, aar.toByteArray());
        System.out.println("Verified " + maps.size() + " byte-identical PDFBox CMaps");
    }

    private static byte[] replaceLoader(byte[] jar) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar));
             ZipOutputStream out = new ZipOutputStream(bytes);
             InputStream loader = PackPdfBox.class.getResourceAsStream("/" + LOADER)) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null;) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                put(out, name, name.equals(LOADER) ? loader.readAllBytes() : in.readAllBytes());
            }
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream out, String name, byte[] data) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0);
        out.putNextEntry(entry);
        out.write(data);
        out.closeEntry();
    }

    private static byte[] archive(Map<String, byte[]> maps) throws IOException {
        ByteArrayOutputStream index = new ByteArrayOutputStream();
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        DataOutputStream header = new DataOutputStream(index);
        header.writeShort(maps.size());
        // ASCII names use one byte per character in writeUTF, plus two bytes for length.
        int indexSize = 2 + maps.keySet().stream().mapToInt(s -> 10 + s.length()).sum();
        for (var map : maps.entrySet()) {
            byte[] bytes = encode(map.getValue());
            header.writeUTF(map.getKey());
            header.writeInt(indexSize + payload.size() - header.size() - 8);
            header.writeInt(bytes.length);
            payload.write(bytes);
        }
        payload.writeTo(index);
        return index.toByteArray();
    }

    // Encode common 16-bit CMap rows. Keep comments, notices, long Unicode sequences,
    // uncommon spacing, usecmap directives and every other byte as literal text.
    private static byte[] encode(byte[] text) throws IOException {
        String input = new String(text, StandardCharsets.US_ASCII);
        ByteArrayOutputStream tokens = new ByteArrayOutputStream();
        ByteArrayOutputStream sourceLow = new ByteArrayOutputStream(), sourceHigh = new ByteArrayOutputStream();
        ByteArrayOutputStream targetLow = new ByteArrayOutputStream(), targetHigh = new ByteArrayOutputStream();
        ByteArrayOutputStream spans = new ByteArrayOutputStream();
        int cursor = 0, prevSource = 0, prevTarget = 0;
        Matcher m = ROW.matcher(input);
        while (m.find()) {
            int start = Integer.parseInt(m.group(1), 16);
            int last = m.group(2) == null ? start : Integer.parseInt(m.group(2), 16);
            int target = m.group(4) == null ? Integer.parseInt(m.group(5)) : Integer.parseInt(m.group(4), 16);
            if (last < start || last - start > 255 || target > 65535) continue;
            tokens.write(text, cursor, m.start() - cursor);
            cursor = m.end();
            int flags = (m.group(4) != null ? HEX : 0) | (m.group(2) != null ? RANGE : 0)
                | (m.group(3).isEmpty() ? 0 : EXTRA_SPACE);
            for (int i = m.start(); i < m.end(); i++) {
                if (text[i] >= 'A' && text[i] <= 'F') flags |= UPPER;
            }
            tokens.write(128 | flags);
            sourceLow.write(start - prevSource);
            sourceHigh.write((start - prevSource) >> 8);
            targetLow.write(target - prevTarget);
            targetHigh.write((target - prevTarget) >> 8);
            if (m.group(2) != null) spans.write(last - start);
            prevSource = last;
            prevTarget = target + last - start;
        }
        tokens.write(text, cursor, text.length - cursor);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(text.length);
        out.writeInt(sourceLow.size());
        out.writeInt(tokens.size());
        for (var column : Arrays.asList(tokens, sourceLow, sourceHigh, targetLow, targetHigh, spans)) {
            column.writeTo(out);
        }
        return bytes.toByteArray();
    }
}
