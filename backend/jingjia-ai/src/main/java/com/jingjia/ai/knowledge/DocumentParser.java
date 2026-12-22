package com.jingjia.ai.knowledge;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** PDF 逐页提取文本；纯文本/Markdown 按空行分段。 */
public final class DocumentParser {

    public static final int MAX_CHARS = 2_000_000;
    public static final int MAX_PAGES = 500;

    public record Segment(String locator, String text) {
    }

    public record Parsed(List<Segment> segments, int pageCount, int charCount) {
    }

    public Parsed parse(Path path, String type) throws IOException {
        long size = Files.size(path);
        if (size > KnowledgeFiles.MAX_BYTES) {
            throw new KnowledgeFiles.FileLimitException();
        }
        if ("application/pdf".equals(type)) {
            return parsePdf(path);
        }
        return parseText(path, type);
    }

    private Parsed parsePdf(Path path) {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            if (document.isEncrypted()) {
                throw new InvalidDocumentException();
            }
            int pages = document.getNumberOfPages();
            if (pages < 1 || pages > MAX_PAGES) {
                throw new InvalidDocumentException();
            }
            List<Segment> segments = new ArrayList<>();
            int chars = 0;
            for (int page = 1; page <= pages; page++) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document);
                if (text == null) {
                    text = "";
                }
                chars += text.length();
                if (chars > MAX_CHARS) {
                    throw new DocumentLimitException(pages, chars);
                }
                String trimmed = text.strip();
                if (!trimmed.isEmpty()) {
                    segments.add(new Segment("第 " + page + " 页", trimmed));
                }
            }
            return new Parsed(List.copyOf(segments), pages, chars);
        } catch (DocumentLimitException | InvalidDocumentException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new InvalidDocumentException();
        }
    }

    private Parsed parseText(Path path, String type) {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(path);
        } catch (IOException e) {
            throw new InvalidDocumentException();
        }
        String raw;
        try {
            var decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            raw = decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new InvalidDocumentException();
        }
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        int chars = normalized.length();
        if (chars > MAX_CHARS) {
            throw new DocumentLimitException(1, chars);
        }
        List<Segment> segments = new ArrayList<>();
        StringBuilder paragraph = new StringBuilder();
        int paragraphNo = 0;
        for (String line : normalized.split("\n", -1)) {
            if (line.isBlank()) {
                if (paragraph.length() > 0) {
                    paragraphNo++;
                    segments.add(new Segment("第 " + paragraphNo + " 段", paragraph.toString().strip()));
                    paragraph.setLength(0);
                }
            } else {
                if (paragraph.length() > 0) {
                    paragraph.append('\n');
                }
                paragraph.append(line);
            }
        }
        if (paragraph.length() > 0) {
            paragraphNo++;
            segments.add(new Segment("第 " + paragraphNo + " 段", paragraph.toString().strip()));
        }
        return new Parsed(List.copyOf(segments), 1, chars);
    }

    public static class InvalidDocumentException extends RuntimeException {
    }

    public static class DocumentLimitException extends RuntimeException {
        public final int pages;
        public final int chars;

        public DocumentLimitException(int pages, int chars) {
            this.pages = pages;
            this.chars = chars;
        }
    }
}
