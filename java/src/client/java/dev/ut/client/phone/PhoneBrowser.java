package dev.ut.client.phone;

import dev.ut.parallel.UtExecutors;
import net.minecraft.client.MinecraftClient;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The smartphone's text browser (improvement session 4, team P): the
 * browser that works WITHOUT the Web UI backend. It fetches one page
 * at a time over plain HTTP GET on a worker thread, reduces the HTML
 * to readable text lines plus tappable links, and the vanilla
 * {@link PhoneScreen} renders the result on its ブラウザ tab.
 *
 * Safety properties, by construction:
 *  - plain GET only, no request body, no cookies (HttpURLConnection
 *    keeps none), no page resources are fetched — only the document
 *    the player asked for;
 *  - NO script execution of any kind: the HTML is parsed as text and
 *    &lt;script&gt;/&lt;style&gt; content is discarded, never run;
 *  - http/https URLs only; redirects are followed manually (max 5)
 *    so cross-scheme hops stay visible to the same checks;
 *  - the response is capped (512 KiB) and the line count is capped,
 *    so a hostile or broken page cannot exhaust memory.
 *
 * All state is static so it survives the phone screen being rebuilt
 * on every server data payload (the same reason the message draft
 * and taxi coordinate inputs live in {@link PhoneClient}).
 */
public final class PhoneBrowser {
    private PhoneBrowser() {
    }

    public enum Status {IDLE, LOADING, OK, ERROR}

    /** One displayable line; {@code link} is non-null for link lines. */
    public record Line(String text, String link) {
    }

    private record FetchResult(String finalUrl, String title, List<Line> lines,
                               String error, boolean truncated) {
        static FetchResult ok(String url, String title, List<Line> lines, boolean truncated) {
            return new FetchResult(url, title, lines, null, truncated);
        }

        static FetchResult error(String message) {
            return new FetchResult("", "", List.of(), message, false);
        }
    }

    private static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_LINES = 500;
    private static final int MAX_LINE_CHARS = 300;
    private static final int MAX_REDIRECTS = 5;
    private static final String HOME_URL = "https://example.com";

    // -- session state (survives phone screen rebuilds) --------------
    public static String currentUrl = "";
    public static String title = "";
    public static Status status = Status.IDLE;
    public static String statusText = "";
    public static List<Line> lines = List.of();
    public static String urlDraft = "";
    public static int scroll = 0;
    /** Bumped whenever the displayable content changes. */
    public static int contentVersion = 0;

    private static final Deque<String> backStack = new ArrayDeque<>();
    private static final Deque<String> forwardStack = new ArrayDeque<>();
    private static boolean started;
    private static int generation;

    // ------------------------------------------------------------------
    // Navigation API (called from the phone screen)
    // ------------------------------------------------------------------

    /** Load the home page the first time the browser tab is opened. */
    public static void ensureStarted() {
        if (started) return;
        started = true;
        open(HOME_URL);
    }

    /** Fresh entry point (e.g. fallback from the Web browser). */
    public static void open(String url) {
        started = true;
        backStack.clear();
        forwardStack.clear();
        String target = normalizeInput(url);
        if (target == null) {
            showError("対応していないURLです（http / https のみ）: " + url);
            return;
        }
        load(target);
    }

    /** Navigate from the address bar or a link: pushes history. */
    public static void navigate(String rawUrl) {
        String target = normalizeInput(rawUrl);
        if (target == null) {
            showError("対応していないURLです（http / https のみ）: " + rawUrl);
            return;
        }
        if (!currentUrl.isEmpty() && !currentUrl.equals(target)) {
            backStack.push(currentUrl);
            while (backStack.size() > 50) backStack.removeLast();
        }
        forwardStack.clear();
        load(target);
    }

    public static boolean canBack() {
        return !backStack.isEmpty();
    }

    public static boolean canForward() {
        return !forwardStack.isEmpty();
    }

    public static void back() {
        if (backStack.isEmpty() || status == Status.LOADING) return;
        if (!currentUrl.isEmpty()) forwardStack.push(currentUrl);
        load(backStack.pop());
    }

    public static void forward() {
        if (forwardStack.isEmpty() || status == Status.LOADING) return;
        if (!currentUrl.isEmpty()) backStack.push(currentUrl);
        load(forwardStack.pop());
    }

    public static void reload() {
        if (currentUrl.isEmpty() || status == Status.LOADING) return;
        load(currentUrl);
    }

    /** Normalize user input into an http(s) URL, or null if unusable. */
    public static String normalizeInput(String raw) {
        String u = raw == null ? "" : raw.trim();
        if (u.isEmpty()) return HOME_URL;
        String lower = u.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return u;
        }
        if (u.contains("://")) return null; // some other scheme: refuse
        if (u.chars().anyMatch(Character::isWhitespace)) return null;
        return "https://" + u;
    }

    // ------------------------------------------------------------------
    // Loading
    // ------------------------------------------------------------------

    private static void load(String url) {
        final int gen = ++generation;
        currentUrl = url;
        urlDraft = url;
        title = "";
        lines = List.of();
        scroll = 0;
        status = Status.LOADING;
        statusText = "読み込み中…";
        contentVersion++;
        UtExecutors.workers().submit(() -> {
            FetchResult result = fetch(url);
            MinecraftClient client = MinecraftClient.getInstance();
            if (client != null) {
                client.execute(() -> apply(gen, result));
            }
        });
    }

    private static void apply(int gen, FetchResult result) {
        if (gen != generation) return; // a newer navigation superseded this one
        if (result.error() != null) {
            showError(result.error());
            return;
        }
        currentUrl = result.finalUrl();
        urlDraft = result.finalUrl();
        title = result.title();
        lines = result.lines();
        scroll = 0;
        status = Status.OK;
        statusText = result.truncated()
                ? "ページが大きいため、一部のみ表示しています"
                : result.finalUrl();
        contentVersion++;
    }

    private static void showError(String message) {
        status = Status.ERROR;
        statusText = message;
        title = "";
        lines = List.of(
                new Line("ページを開けませんでした。", null),
                new Line(message, null),
                new Line("URLを確認して、もう一度お試しください。", null));
        contentVersion++;
    }

    // ------------------------------------------------------------------
    // Fetching (worker thread; pure I/O over the captured URL)
    // ------------------------------------------------------------------

    private static FetchResult fetch(String startUrl) {
        String url = startUrl;
        try {
            for (int hop = 0; ; hop++) {
                URL u = URI.create(url).toURL();
                if (!"http".equals(u.getProtocol()) && !"https".equals(u.getProtocol())) {
                    return FetchResult.error("対応していないURLです（http / https のみ）");
                }
                HttpURLConnection conn = (HttpURLConnection) u.openConnection();
                conn.setRequestMethod("GET");
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (ULTIMATE TRANSPORTATION phone text browser)");
                conn.setRequestProperty("Accept", "text/html, text/plain;q=0.8");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (location == null || hop >= MAX_REDIRECTS) {
                        return FetchResult.error("リダイレクトが多すぎます（HTTP " + code + "）");
                    }
                    url = URI.create(url).resolve(location).toString();
                    continue;
                }
                if (code < 200 || code >= 300) {
                    conn.disconnect();
                    return FetchResult.error(describeHttpError(code));
                }
                String contentType = conn.getContentType();
                if (contentType != null) {
                    String ct = contentType.toLowerCase(Locale.ROOT);
                    if (!ct.contains("text/html") && !ct.contains("text/plain")
                            && !ct.contains("application/xhtml")) {
                        conn.disconnect();
                        return FetchResult.error(
                                "テキストで表示できない種類のページです（" + contentType + "）");
                    }
                }
                byte[] body;
                boolean truncated = false;
                try (InputStream in = conn.getInputStream()) {
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] chunk = new byte[8192];
                    int n;
                    while ((n = in.read(chunk)) >= 0) {
                        buf.write(chunk, 0, n);
                        if (buf.size() > MAX_BYTES) {
                            truncated = true;
                            break;
                        }
                    }
                    body = buf.toByteArray();
                }
                conn.disconnect();
                Charset charset = pickCharset(contentType, body);
                String text = new String(body, charset);
                boolean plain = contentType != null
                        && contentType.toLowerCase(Locale.ROOT).contains("text/plain");
                return parse(url, text, plain, truncated);
            }
        } catch (Exception e) {
            String msg = e.getMessage();
            return FetchResult.error("接続できませんでした"
                    + (msg != null && !msg.isBlank() ? "（" + msg + "）" : ""));
        }
    }

    private static String describeHttpError(int code) {
        return switch (code) {
            case 400 -> "リクエストが正しくありません（HTTP 400）";
            case 401, 403 -> "このページは表示が許可されていません（HTTP " + code + "）";
            case 404 -> "ページが見つかりません（HTTP 404）";
            case 410 -> "ページは削除されています（HTTP 410）";
            default -> code >= 500
                    ? "サーバー側のエラーです（HTTP " + code + "）"
                    : "開けませんでした（HTTP " + code + "）";
        };
    }

    private static Charset pickCharset(String contentType, byte[] body) {
        if (contentType != null) {
            Matcher m = Pattern.compile("charset=([A-Za-z0-9._-]+)").matcher(contentType);
            if (m.find()) {
                try {
                    return Charset.forName(m.group(1));
                } catch (Exception ignored) {
                }
            }
        }
        // Sniff a <meta charset> in the first bytes (ASCII-safe scan).
        String head = new String(body, 0, Math.min(body.length, 2048), StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("(?i)charset\\s*=\\s*\"?([A-Za-z0-9._-]+)").matcher(head);
        if (m.find()) {
            try {
                return Charset.forName(m.group(1));
            } catch (Exception ignored) {
            }
        }
        return StandardCharsets.UTF_8;
    }

    // ------------------------------------------------------------------
    // HTML -> text lines (no script is ever executed; tags are text)
    // ------------------------------------------------------------------

    private static final Pattern TITLE =
            Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern DEAD_BLOCKS =
            Pattern.compile("(?is)<(script|style|noscript|svg|head)[^>]*>.*?</\\1>");
    private static final Pattern COMMENTS = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern BLOCK_TAG = Pattern.compile(
            "(?i)</?(p|div|br|li|ul|ol|tr|table|h[1-6]|section|article|header|footer"
                    + "|blockquote|pre|hr|figure|figcaption|nav|main|form|button)[^>]*>");
    private static final Pattern ANCHOR = Pattern.compile(
            "(?is)<a\\s[^>]*?href\\s*=\\s*\"([^\"]*)\"[^>]*>(.*?)</a\\s*>"
                    + "|<a\\s[^>]*?href\\s*=\\s*'([^']*)'[^>]*>(.*?)</a\\s*>");
    private static final Pattern ANY_TAG = Pattern.compile("(?s)<[^>]*>");

    private static FetchResult parse(String pageUrl, String html, boolean plain,
                                     boolean truncated) {
        if (plain) {
            List<Line> out = new ArrayList<>();
            for (String raw : html.split("\n")) {
                addLine(out, raw.strip(), null);
                if (out.size() >= MAX_LINES) break;
            }
            return FetchResult.ok(pageUrl, pageUrl, out, truncated);
        }
        String title = "";
        Matcher tm = TITLE.matcher(html);
        if (tm.find()) title = cleanText(tm.group(1));

        String body = DEAD_BLOCKS.matcher(html).replaceAll(" ");
        body = COMMENTS.matcher(body).replaceAll(" ");

        List<Line> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        Matcher am = ANCHOR.matcher(body);
        int pos = 0;
        while (am.find()) {
            appendText(out, current, body.substring(pos, am.start()));
            String href = am.group(1) != null ? am.group(1) : am.group(3);
            String label = cleanText(am.group(1) != null ? am.group(2) : am.group(4));
            flush(out, current);
            String resolved = resolveLink(pageUrl, href);
            if (resolved != null) {
                if (label.isEmpty()) label = href;
                addLine(out, label, resolved);
            } else if (!label.isEmpty()) {
                addLine(out, label, null);
            }
            pos = am.end();
            if (out.size() >= MAX_LINES) break;
        }
        if (out.size() < MAX_LINES) {
            appendText(out, current, body.substring(pos));
            flush(out, current);
        }
        if (out.isEmpty()) {
            out.add(new Line("（表示できるテキストがありませんでした）", null));
        }
        return FetchResult.ok(pageUrl, title, out, truncated);
    }

    /** Resolve a link href against the page URL; null = not followable. */
    private static String resolveLink(String pageUrl, String href) {
        if (href == null) return null;
        String h = href.trim();
        if (h.isEmpty() || h.startsWith("#")) return null;
        String lower = h.toLowerCase(Locale.ROOT);
        if (lower.startsWith("javascript:") || lower.startsWith("mailto:")
                || lower.startsWith("tel:") || lower.startsWith("data:")) {
            return null;
        }
        try {
            URI resolved = URI.create(pageUrl).resolve(h);
            String scheme = resolved.getScheme();
            if (!"http".equals(scheme) && !"https".equals(scheme)) return null;
            return resolved.toString();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Append a text segment, honouring block-level line breaks. */
    private static void appendText(List<Line> out, StringBuilder current, String segment) {
        String withBreaks = BLOCK_TAG.matcher(segment).replaceAll("\n");
        String noTags = ANY_TAG.matcher(withBreaks).replaceAll("");
        String decoded = decodeEntities(noTags);
        String[] parts = decoded.split("\n", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) flush(out, current); // a block boundary was here
            String cleaned = parts[i].replaceAll("\\s+", " ").strip();
            if (!cleaned.isEmpty()) {
                if (current.length() > 0) current.append(' ');
                current.append(cleaned);
            }
            if (out.size() >= MAX_LINES) return;
        }
    }

    private static void flush(List<Line> out, StringBuilder current) {
        if (current.length() == 0) return;
        addLine(out, current.toString(), null);
        current.setLength(0);
    }

    private static void addLine(List<Line> out, String text, String link) {
        if (text == null || text.isEmpty() || out.size() >= MAX_LINES) return;
        if (text.length() > MAX_LINE_CHARS) text = text.substring(0, MAX_LINE_CHARS) + "…";
        out.add(new Line(text, link));
    }

    private static String cleanText(String htmlFragment) {
        String noTags = ANY_TAG.matcher(htmlFragment).replaceAll(" ");
        return decodeEntities(noTags).replaceAll("\\s+", " ").strip();
    }

    private static String decodeEntities(String s) {
        String out = s.replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'");
        // Numeric entities (decimal and hex), decoded after &amp; so
        // an escaped "&amp;#123;" is not double-decoded.
        Matcher dec = Pattern.compile("&#(\\d+);").matcher(out);
        StringBuilder sb = new StringBuilder();
        while (dec.find()) {
            String rep = " ";
            try {
                int cp = Integer.parseInt(dec.group(1));
                if (cp > 0 && cp <= 0x10FFFF) rep = Character.toString(cp);
            } catch (NumberFormatException ignored) {
            }
            dec.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        dec.appendTail(sb);
        Matcher hex = Pattern.compile("(?i)&#x([0-9a-f]+);").matcher(sb.toString());
        StringBuilder sb2 = new StringBuilder();
        while (hex.find()) {
            String rep = " ";
            try {
                int cp = Integer.parseInt(hex.group(1), 16);
                if (cp > 0 && cp <= 0x10FFFF) rep = Character.toString(cp);
            } catch (NumberFormatException ignored) {
            }
            hex.appendReplacement(sb2, Matcher.quoteReplacement(rep));
        }
        hex.appendTail(sb2);
        return sb2.toString().replace("&amp;", "&");
    }
}
