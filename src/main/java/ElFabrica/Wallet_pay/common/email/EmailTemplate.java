package ElFabrica.Wallet_pay.common.email;

import java.util.ArrayList;
import java.util.List;

/**
 * The single Wallet Pay e-mail layout, rendered as plain text and as HTML from the same blocks. Every value is
 * escaped in the HTML, so user-controlled text (names, descriptions) cannot inject markup. Inline styles only: e-mail
 * clients ignore style sheets.
 */
public final class EmailTemplate {

    public record Rendered(String text, String html) {
    }

    private sealed interface Block permits Paragraph, Button, Code, Items {
    }

    private record Paragraph(String text) implements Block {
    }

    private record Button(String label, String url) implements Block {
    }

    private record Code(String label, String value) implements Block {
    }

    private record Items(List<String> lines) implements Block {
    }

    private static final String BRAND = "Wallet Pay";
    private static final String DEFAULT_FOOTER =
            "Esta é uma mensagem automática do Wallet Pay. Não responda este e-mail.";

    private final String heading;
    private final List<Block> blocks = new ArrayList<>();
    private String footer = DEFAULT_FOOTER;

    private EmailTemplate(String heading) {
        this.heading = heading;
    }

    public static EmailTemplate titled(String heading) {
        return new EmailTemplate(heading);
    }

    public EmailTemplate paragraph(String text) {
        blocks.add(new Paragraph(text));
        return this;
    }

    public EmailTemplate button(String label, String url) {
        blocks.add(new Button(label, url));
        return this;
    }

    public EmailTemplate code(String label, String value) {
        blocks.add(new Code(label, value));
        return this;
    }

    public EmailTemplate items(List<String> lines) {
        blocks.add(new Items(List.copyOf(lines)));
        return this;
    }

    /** Replaces the default footer line (kept under the automatic-message notice). */
    public EmailTemplate footer(String text) {
        this.footer = text + "\n" + DEFAULT_FOOTER;
        return this;
    }

    public EmailMessage to(String recipient, String subject) {
        Rendered rendered = render();
        return new EmailMessage(recipient, subject, rendered.text(), rendered.html());
    }

    public Rendered render() {
        return new Rendered(text(), html());
    }

    private String text() {
        StringBuilder out = new StringBuilder(heading).append("\n\n");
        for (Block block : blocks) {
            switch (block) {
                case Paragraph p -> out.append(p.text()).append("\n\n");
                case Button b -> out.append(b.label()).append(": ").append(b.url()).append("\n\n");
                case Code c -> out.append(c.label()).append(": ").append(c.value()).append("\n\n");
                case Items i -> {
                    for (String line : i.lines()) {
                        out.append("- ").append(line).append('\n');
                    }
                    out.append('\n');
                }
            }
        }
        return out.append("--\n").append(footer).append('\n').toString();
    }

    private String html() {
        StringBuilder body = new StringBuilder();
        for (Block block : blocks) {
            switch (block) {
                case Paragraph p -> body.append("<p style=\"margin:0 0 16px;line-height:1.5\">")
                        .append(escape(p.text()).replace("\n", "<br>")).append("</p>");
                case Button b -> body.append("<p style=\"margin:24px 0\"><a href=\"").append(escape(b.url()))
                        .append("\" style=\"background:#0f766e;color:#ffffff;padding:12px 20px;border-radius:6px;"
                                + "text-decoration:none;font-weight:600;display:inline-block\">")
                        .append(escape(b.label())).append("</a></p>");
                case Code c -> body.append("<p style=\"margin:0 0 16px;line-height:1.5\">").append(escape(c.label()))
                        .append(":<br><code style=\"font-size:15px;background:#f1f5f9;padding:4px 8px;"
                                + "border-radius:4px;word-break:break-all\">")
                        .append(escape(c.value())).append("</code></p>");
                case Items i -> {
                    body.append("<ul style=\"margin:0 0 16px;padding-left:20px;line-height:1.5\">");
                    for (String line : i.lines()) {
                        body.append("<li style=\"margin-bottom:8px\">").append(escape(line)).append("</li>");
                    }
                    body.append("</ul>");
                }
            }
        }
        return "<!doctype html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\"><title>" + escape(heading)
                + "</title></head><body style=\"margin:0;background:#f8fafc;font-family:Arial,Helvetica,sans-serif;"
                + "color:#0f172a\"><table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">"
                + "<tr><td align=\"center\" style=\"padding:24px 12px\"><table role=\"presentation\" width=\"100%\" "
                + "cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:560px;background:#ffffff;"
                + "border:1px solid #e2e8f0;border-radius:8px\"><tr><td style=\"padding:20px 24px;"
                + "border-bottom:1px solid #e2e8f0;font-weight:700;font-size:18px;color:#0f766e\">" + BRAND
                + "</td></tr><tr><td style=\"padding:24px\"><h1 style=\"margin:0 0 16px;font-size:20px\">"
                + escape(heading) + "</h1>" + body + "</td></tr><tr><td style=\"padding:16px 24px;"
                + "border-top:1px solid #e2e8f0;font-size:12px;color:#64748b;line-height:1.5\">"
                + escape(footer).replace("\n", "<br>") + "</td></tr></table></td></tr></table></body></html>";
    }

    static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            switch (c) {
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '&' -> out.append("&amp;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
