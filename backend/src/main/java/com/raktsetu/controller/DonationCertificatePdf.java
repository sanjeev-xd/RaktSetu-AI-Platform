package com.raktsetu.controller;

import com.raktsetu.service.DonorRewardsService.RewardEvent;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.AttributedString;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Produces a single-page PDF with a locally rendered certificate image. */
final class DonationCertificatePdf {
    private static final int WIDTH = 1684;
    private static final int HEIGHT = 1191;
    private static final Color IVORY = new Color(255, 253, 248);
    private static final Color NAVY = new Color(27, 39, 62);
    private static final Color MAROON = new Color(111, 34, 54);
    private static final Color GOLD = new Color(170, 132, 64);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH);
    private DonationCertificatePdf() {}

    static byte[] render(RewardEvent event) throws IOException {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = image.createGraphics();
        try {
            pen.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            drawCertificate(pen, event);
        } finally {
            pen.dispose();
        }
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "jpeg", jpeg)) throw new IOException("Certificate image encoder unavailable");
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>();
        write(pdf, "%PDF-1.4\n");
        object(pdf, offsets, "<< /Type /Catalog /Pages 2 0 R >>");
        object(pdf, offsets, "<< /Type /Pages /Kids [3 0 R] /Count 1 >>");
        object(pdf, offsets, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 841.89 595.28]"
                + " /Resources << /XObject << /Im 4 0 R >> >> /Contents 5 0 R >>");
        stream(pdf, offsets, "/Type /XObject /Subtype /Image /Width " + WIDTH + " /Height " + HEIGHT
                + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode", jpeg.toByteArray());
        stream(pdf, offsets, "", "q 841.89 0 0 595.28 0 0 cm /Im Do Q\n".getBytes(StandardCharsets.US_ASCII));
        int xref = pdf.size();
        write(pdf, "xref\n0 6\n0000000000 65535 f \n");
        for (int offset : offsets) write(pdf, String.format(Locale.ROOT, "%010d 00000 n \n", offset));
        write(pdf, "trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        return pdf.toByteArray();
    }

    private static void drawCertificate(Graphics2D pen, RewardEvent event) {
        int middle = WIDTH / 2;
        pen.setColor(IVORY);
        pen.fillRect(0, 0, WIDTH, HEIGHT);
        pen.setColor(MAROON);
        pen.setStroke(new BasicStroke(5));
        pen.drawRect(39, 39, WIDTH - 78, HEIGHT - 78);
        pen.setColor(GOLD);
        pen.setStroke(new BasicStroke(2));
        pen.drawRect(58, 58, WIDTH - 116, HEIGHT - 116);
        for (int x : new int[]{76, WIDTH - 76}) {
            for (int y : new int[]{76, HEIGHT - 76}) {
                int dx = x == 76 ? 1 : -1;
                int dy = y == 76 ? 1 : -1;
                pen.drawLine(x, y, x + dx * 115, y);
                pen.drawLine(x, y, x, y + dy * 115);
                Path2D diamond = new Path2D.Double();
                diamond.moveTo(x + dx * 19, y + dy * 10);
                diamond.lineTo(x + dx * 28, y + dy * 19);
                diamond.lineTo(x + dx * 19, y + dy * 28);
                diamond.lineTo(x + dx * 10, y + dy * 19);
                diamond.closePath();
                pen.fill(diamond);
            }
        }
        drop(pen, middle - 160, 301, 320, new Color(249, 240, 231));
        drop(pen, middle - 26, 105, 52, MAROON);
        text(pen, "RaktSetu AI", Font.SERIF, Font.BOLD, NAVY, 38, middle, 163, 1000, 55);
        text(pen, "CERTIFICATE OF APPRECIATION", Font.SERIF, Font.BOLD, MAROON, 59, middle, 230, 1420, 85);
        pen.setColor(GOLD);
        pen.drawLine(middle - 150, 333, middle + 150, 333);
        text(pen, "Presented to", Font.SANS_SERIF, Font.PLAIN, NAVY, 25, middle, 358, 800, 45);
        text(pen, event.donorName(), Font.SERIF, Font.ITALIC, MAROON, 75, middle, 409, 1330, 168);
        text(pen, "In appreciation of your completed voluntary blood donation and your contribution to the community.",
                Font.SERIF, Font.PLAIN, NAVY, 33, middle, 590, 1120, 105);

        pen.setColor(GOLD);
        pen.drawOval(middle - 68, 700, 136, 136);
        pen.drawOval(middle - 60, 708, 120, 120);
        drop(pen, middle - 13, 718, 26, MAROON);
        text(pen, "VOLUNTARY\nBLOOD DONOR", Font.SANS_SERIF, Font.BOLD, MAROON, 15, middle, 748, 110, 50);

        pen.setColor(GOLD);
        pen.drawLine(132, 860, WIDTH - 132, 860);
        footer(pen, "ISSUING HOSPITAL", event.issuer(), 407, 550);
        footer(pen, "DONATION DATE", DATE.format(event.donationDate()), 890, 320);
        footer(pen, "ISSUANCE DATE", DATE.format(event.issuedAt().atOffset(ZoneOffset.UTC)), 1280, 320);
        text(pen, "CERTIFICATE ID  " + event.id(), Font.SANS_SERIF, Font.PLAIN, NAVY, 19, middle, 1020, 1410, 30);
        text(pen, "For recognition only. This certificate does not certify medical fitness and is not a government document.",
                Font.SANS_SERIF, Font.PLAIN, NAVY, 18, middle, 1060, 1410, 36);
    }

    private static void footer(Graphics2D pen, String label, String value, int x, int width) {
        text(pen, label, Font.SANS_SERIF, Font.BOLD, MAROON, 18, x, 881, width, 30);
        text(pen, value, Font.SERIF, Font.PLAIN, NAVY, 27, x, 917, width, 90);
    }

    private static void drop(Graphics2D pen, int x, int y, int size, Color color) {
        Path2D shape = new Path2D.Double();
        shape.moveTo(x + size * .5, y);
        shape.curveTo(x + size * .38, y + size * .24, x + size * .11, y + size * .46, x + size * .11, y + size * .65);
        shape.curveTo(x + size * .11, y + size * 1.12, x + size * .89, y + size * 1.12, x + size * .89, y + size * .65);
        shape.curveTo(x + size * .89, y + size * .46, x + size * .62, y + size * .24, x + size * .5, y);
        shape.closePath();
        pen.setColor(color);
        pen.fill(shape);
    }

    private static void text(Graphics2D pen, String value, String family, int style, Color color, int fontSize,
                             int center, int top, int width, int height) {
        String clean = value.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}&&[^\\n]]", " ").strip();
        if (clean.isEmpty()) return;
        List<TextLayout> lines;
        float used;
        do {
            lines = new ArrayList<>();
            used = 0;
            for (String paragraph : clean.split("\n")) {
                if (paragraph.isBlank()) continue;
                AttributedString shaped = withFontFallback(paragraph, new Font(family, style, fontSize));
                var measure = new LineBreakMeasurer(shaped.getIterator(), pen.getFontRenderContext());
                while (measure.getPosition() < paragraph.length()) {
                    TextLayout line = measure.nextLayout(width);
                    lines.add(line);
                    used += line.getAscent() + line.getDescent() + line.getLeading();
                }
            }
            if (used <= height) break;
            fontSize--;
        } while (fontSize >= 8);
        float y = top + (height - used) / 2;
        pen.setColor(color);
        for (TextLayout line : lines) {
            y += line.getAscent();
            var bounds = line.getBounds();
            line.draw(pen, (float) (center - bounds.getCenterX()), y);
            y += line.getDescent() + line.getLeading();
        }
    }

    private static AttributedString withFontFallback(String text, Font preferred) {
        AttributedString result = new AttributedString(text);
        Font current = preferred;
        int start = 0;
        for (int offset = 0; offset < text.length();) {
            int codePoint = text.codePointAt(offset);
            int type = Character.getType(codePoint);
            boolean continuation = type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK || type == Character.FORMAT;
            Font next = (continuation && offset > 0) || (!preferred.canDisplay(codePoint) && current.canDisplay(codePoint))
                    ? current : preferred.canDisplay(codePoint) ? preferred : fallback(preferred, codePoint);
            if (!next.equals(current)) {
                if (offset > start) result.addAttribute(TextAttribute.FONT, current, start, offset);
                start = offset;
                current = next;
            }
            offset += Character.charCount(codePoint);
        }
        result.addAttribute(TextAttribute.FONT, current, start, text.length());
        return result;
    }

    private static Font fallback(Font preferred, int codePoint) {
        for (String family : new String[]{"Nirmala UI", "Noto Sans Devanagari", "Mangal", Font.DIALOG}) {
            Font candidate = new Font(family, preferred.getStyle(), preferred.getSize());
            if (candidate.canDisplay(codePoint)) return candidate;
        }
        for (Font installed : InstalledFonts.FONTS) {
            if (installed.canDisplay(codePoint)) return installed.deriveFont(preferred.getStyle(), preferred.getSize2D());
        }
        return preferred;
    }

    private static class InstalledFonts {
        private static final Font[] FONTS = GraphicsEnvironment.getLocalGraphicsEnvironment().getAllFonts();
    }

    private static void object(ByteArrayOutputStream pdf, List<Integer> offsets, String body) {
        offsets.add(pdf.size());
        write(pdf, offsets.size() + " 0 obj\n" + body + "\nendobj\n");
    }

    private static void stream(ByteArrayOutputStream pdf, List<Integer> offsets, String entries, byte[] data) {
        offsets.add(pdf.size());
        write(pdf, offsets.size() + " 0 obj\n<< " + entries + " /Length " + data.length + " >>\nstream\n");
        pdf.writeBytes(data);
        write(pdf, "\nendstream\nendobj\n");
    }

    private static void write(ByteArrayOutputStream pdf, String value) {
        pdf.writeBytes(value.getBytes(StandardCharsets.US_ASCII));
    }
}
