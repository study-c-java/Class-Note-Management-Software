package com.keji.notes;

import android.content.Context;
import android.net.Uri;
import android.util.Xml;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

final class DocumentImport {
    static final String WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    static final int MAX_TEXT = 160_000;
    private static final int MAX_FILE = 12 * 1024 * 1024;
    private static final int MAX_XML = 4 * 1024 * 1024;
    private static final String WORD_XML = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String WORD_XML_STRICT = "http://purl.oclc.org/ooxml/wordprocessingml/main";

    static String read(Context context, Uri uri) throws IOException {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("无法打开所选文件");
            BufferedInputStream buffered = new BufferedInputStream(input);
            buffered.mark(4);
            boolean zip = buffered.read() == 'P' && buffered.read() == 'K'
                && buffered.read() == 3 && buffered.read() == 4;
            buffered.reset();
            String text;
            if (zip) {
                File archive = File.createTempFile("document-import-", ".docx", context.getCacheDir());
                try {
                    try (OutputStream output = new FileOutputStream(archive)) {
                        copy(buffered, output, MAX_FILE);
                    }
                    text = readWord(archive);
                } finally {
                    archive.delete();
                }
            } else {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                copy(buffered, bytes, 4 * MAX_TEXT + 3);
                text = decode(bytes.toByteArray());
            }
            text = DocumentText.withoutStatusText(text);
            if (text.trim().isEmpty()) throw new IOException("文件中没有可导入的正文");
            if (text.length() > MAX_TEXT) throw new IOException("正文过长，请分段导入");
            return text;
        }
    }

    private static void copy(InputStream input, OutputStream output, int limit) throws IOException {
        byte[] buffer = new byte[8192];
        int total = 0;
        for (int count; (count = input.read(buffer)) != -1;) {
            total += count;
            if (total > limit) throw new IOException("文件过大，请分段导入");
            output.write(buffer, 0, count);
        }
    }

    private static String decode(byte[] bytes) throws IOException {
        Charset charset = StandardCharsets.UTF_8;
        if (bytes.length >= 2 && ((bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xfe)
                || (bytes[0] == (byte) 0xfe && bytes[1] == (byte) 0xff))) {
            charset = StandardCharsets.UTF_16;
        }
        String result;
        try {
            result = charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException invalid) {
            if (charset != StandardCharsets.UTF_8) throw new IOException("无法识别文件编码");
            try {
                result = Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            } catch (CharacterCodingException unsupported) {
                throw new IOException("无法识别文件编码");
            }
        }
        if (result.startsWith("\uFEFF")) result = result.substring(1);
        if (result.startsWith("%PDF-") || result.chars().anyMatch(c -> c < 32 && c != '\n' && c != '\r' && c != '\t')) {
            throw new IOException("请选择 TXT、Markdown 或 Word（DOCX）文件");
        }
        return result.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static String readWord(File archive) throws IOException {
        try (ZipFile zip = new ZipFile(archive)) {
            ZipEntry entry = zip.getEntry("word/document.xml");
            if (entry == null) throw new IOException("请选择有效的 Word（DOCX）文件");
            ByteArrayOutputStream xml = new ByteArrayOutputStream();
            try (InputStream input = zip.getInputStream(entry)) {
                copy(input, xml, MAX_XML);
            }
            XmlPullParser parser = Xml.newPullParser();
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
            parser.setInput(new ByteArrayInputStream(xml.toByteArray()), null);
            StringBuilder result = new StringBuilder();
            for (int event = parser.next(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                String namespace = parser.getNamespace();
                if (!WORD_XML.equals(namespace) && !WORD_XML_STRICT.equals(namespace)) continue;
                String name = parser.getName();
                if (event == XmlPullParser.START_TAG && "t".equals(name)) result.append(parser.nextText());
                if (event == XmlPullParser.START_TAG && ("br".equals(name) || "cr".equals(name))) result.append('\n');
                if (event == XmlPullParser.START_TAG && "tab".equals(name)) result.append('\t');
                if (event == XmlPullParser.END_TAG && "p".equals(name)) result.append('\n');
                if (result.length() > MAX_TEXT) throw new IOException("正文过长，请分段导入");
            }
            return result.toString();
        } catch (XmlPullParserException | ZipException invalid) {
            throw new IOException("无法读取 Word 文件，请确认文件完整");
        }
    }
}
