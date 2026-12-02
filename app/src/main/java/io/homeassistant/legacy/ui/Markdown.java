package io.homeassistant.legacy.ui;

import android.text.Html;
import android.text.Spanned;
import android.text.TextUtils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal Markdown renderer (headings, emphasis, links, code, lists, quotes, rules, line breaks) on top of
 * Html.fromHtml. Inline HTML in the source is kept, as the frontend allows a safe subset of it.
 */
public final class Markdown {
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)");
    private static final Pattern AUTOLINK = Pattern.compile("<(https?://[^>\\s]+)>");
    private static final Pattern BOLD = Pattern.compile("(\\*\\*|__)(.+?)\\1");
    private static final Pattern ITALIC = Pattern.compile("(?<![*\\w])([*_])(?!\\s)(.+?)(?<!\\s)\\1(?![*\\w])");
    private static final Pattern STRIKE = Pattern.compile("~~(.+?)~~");
    private static final Pattern CODE = Pattern.compile("`([^`]+)`");
    private static final Pattern IMAGE = Pattern.compile("!\\[([^\\]]*)]\\(([^)]+)\\)");

    private Markdown() {
    }

    public static Spanned toSpanned(String md) {
        return Html.fromHtml(toHtml(md));
    }

    public static String toHtml(String md) {
        if (md == null) return "";
        StringBuilder out = new StringBuilder();
        String[] lines = md.replace("\r\n", "\n").split("\n", -1);
        boolean inCode = false;
        boolean paragraph = false;
        for (String raw : lines) {
            String line = raw;
            if (line.trim().startsWith("```")) {
                inCode = !inCode;
                out.append(inCode ? "<tt>" : "</tt><br>");
                continue;
            }
            if (inCode) {
                out.append(TextUtils.htmlEncode(line).replace(" ", "&nbsp;")).append("<br>");
                continue;
            }
            String t = line.trim();
            if (t.isEmpty()) {
                if (paragraph) out.append("<br><br>");
                paragraph = false;
                continue;
            }
            if (t.matches("^(-{3,}|\\*{3,}|_{3,})$")) {
                out.append("<br>―――――<br>");
                paragraph = false;
                continue;
            }
            int level = 0;
            while (level < t.length() && level < 6 && t.charAt(level) == '#') level++;
            if (level > 0 && level < t.length() && t.charAt(level) == ' ') {
                String size = level <= 2 ? "big" : null;
                String inner = inline(t.substring(level + 1));
                if (paragraph) out.append("<br>");
                out.append("<b>");
                if (size != null) out.append('<').append(size).append('>');
                out.append(inner);
                if (size != null) out.append("</").append(size).append('>');
                out.append("</b><br>");
                paragraph = false;
                continue;
            }
            if (paragraph) out.append(line.endsWith("  ") ? "<br>" : " ");
            if (t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ")) {
                int indent = raw.indexOf(t.charAt(0));
                if (paragraph) out.append("<br>");
                for (int i = 0; i < indent / 2; i++) out.append("&nbsp;&nbsp;&nbsp;");
                out.append("• ").append(inline(t.substring(2)));
                paragraph = true;
                continue;
            }
            if (t.matches("^\\d+[.)] .*")) {
                if (paragraph) out.append("<br>");
                out.append(inline(t));
                paragraph = true;
                continue;
            }
            if (t.startsWith(">")) {
                out.append("<i>").append(inline(t.substring(1).trim())).append("</i>");
                paragraph = true;
                continue;
            }
            out.append(inline(t));
            paragraph = true;
        }
        return out.toString();
    }

    private static String inline(String s) {
        // Images are not displayed inline: keep their alt text.
        s = IMAGE.matcher(s).replaceAll("$1");
        s = replace(CODE, s, m -> "<tt>" + TextUtils.htmlEncode(m.group(1)) + "</tt>");
        s = replace(LINK, s, m -> "<a href=\"" + m.group(2) + "\">" + m.group(1) + "</a>");
        s = AUTOLINK.matcher(s).replaceAll("<a href=\"$1\">$1</a>");
        s = BOLD.matcher(s).replaceAll("<b>$2</b>");
        s = ITALIC.matcher(s).replaceAll("<i>$2</i>");
        s = STRIKE.matcher(s).replaceAll("<strike>$1</strike>");
        return s;
    }

    private interface Fn {
        String apply(Matcher m);
    }

    private static String replace(Pattern p, String s, Fn fn) {
        Matcher m = p.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(fn.apply(m)));
        m.appendTail(sb);
        return sb.toString();
    }
}
