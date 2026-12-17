package com.earthpanda.newsnow.data;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PublicSources {
    private static final Pattern PART = Pattern.compile("\\{([a-zA-Z0-9._]+)\\}");
    private static final Pattern IT_PC = Pattern.compile("^/(\\d+)/(\\d{3})/(\\d{3})\\.htm$");
    private static final Pattern IT_MOBILE = Pattern.compile("^/html/(\\d+)(\\d{3})\\.htm$");
    private static final Pattern APP_GATE = Pattern.compile(
        "(打开|下载|前往|请在)\\s*(?:[㐀-鿿]{0,10})?\\s*(?:App|APP|客户端)\\s*(?:内)?\\s*(?:看|观看|浏览|阅读|查看|获取)?\\s*(?:完整|全部|全文)"
        + "|阅读全文.{0,12}(?:App|APP|客户端)|全文.{0,8}(?:App|APP|客户端).{0,8}(?:阅读|查看)");
    private static final Pattern AUTH_GATE = Pattern.compile(
        "请登录.{0,8}(?:查看|阅读|继续)|会员专享|仅限订阅用户|登录后可查看全文|订阅后继续阅读"
        + "|you must be (?:logged|signed) in|continue reading with a subscription|subscribe to continue reading",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern PREVIEW_GATE = Pattern.compile(
        "(?:点击|点此|戳此|继续)(?:查看|阅读)(?:详情|全文|原文)?\\s*[.。…]*$");
    private static final String BODY_SELECTORS = "#paragraph, #article_content, #articleContent, #artibody, "
        + "#articleBody, #article-detail, #post-content, #post_content, #content_views, "
        + ".article-content, .article__content, .article-body, .article-body-text, .article-detail-content, "
        + ".article-content__text, .content__article-body, .article-item-content, .articleDetail, "
        + ".news-content, .post-content, .post-body, .markdown-body, .rich_media_content, .RichText, "
        + ".bbs-content, .thread-content, .topic-content, .topic-richtext, article";

    public record Row(String title, String url, String time, String image, String summary, String fullText) {}
    public record ListResult(List<Row> rows, String problem, String endpoint) {}
    public record Detail(String kind, String text, String image, String reason, String page) {}
    private record Response(int code, byte[] bytes, String type, String url) {}

    private PublicSources() {}

    public static ListResult read(JSONObject feed) {
        String kind = feed.optString("kind");
        String endpoint = kind.equals("daily")
            ? "https://api-hot.imsyy.top/" + feed.optString("id") : formatUrl(feed.optString("url"));
        if (endpoint.isEmpty()) return new ListResult(new ArrayList<>(), "无适用的公开列表接口", "");
        Map<String, Row> rows = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        for (String url : endpoint.split(";")) {
            try {
                Response response = get(url);
                if (response.code != 200) {
                    problems.add("HTTP " + response.code);
                    continue;
                }
                List<Row> parsed = parse(feed, kind, response);
                if (parsed.isEmpty()) problems.add("无可解析条目");
                for (Row row : parsed) rows.putIfAbsent(row.url, row);
            } catch (Exception failure) {
                problems.add(failure.getClass().getSimpleName());
            }
        }
        return new ListResult(new ArrayList<>(rows.values()),
            rows.isEmpty() ? String.join(" / ", problems) : "", endpoint);
    }

    private static List<Row> parse(JSONObject feed, String kind, Response response) throws Exception {
        List<Row> rows = new ArrayList<>();
        String base = response.url;
        if (kind.equals("rss")) {
            Document doc = Jsoup.parse(new ByteArrayInputStream(response.bytes), null, base, Parser.xmlParser());
            for (Element element : doc.select("item,entry")) {
                String title = element.select("title").first() == null ? "" : element.select("title").first().text();
                Element link = element.select("link").first();
                String url = link == null ? "" : link.hasAttr("href") ? link.attr("href") : link.text();
                Element description = element.select("description,summary").first();
                String raw = description == null ? "" : description.text();
                Document descriptionDoc = Jsoup.parse(raw, base);
                Element photo = descriptionDoc.selectFirst("img[src]");
                String time = element.select("pubDate,updated,published").text();
                add(rows, base, title, url, time, photo == null ? "" : photo.absUrl("src"), descriptionDoc.text(), "");
            }
            return rows;
        }
        if (kind.equals("html")) {
            String charset = feed.optString("id").equals("zaobao") ? "GB18030" : null;
            Document doc = Jsoup.parse(new ByteArrayInputStream(response.bytes), charset, base);
            for (Element element : doc.select(feed.optString("rows"))) {
                add(rows, base, elementValue(element, feed.optString("title")),
                    elementValue(element, feed.optString("link")), elementValue(element, feed.optString("time")),
                    elementValue(element, feed.optString("image")), elementValue(element, feed.optString("description")), "");
            }
            return rows;
        }
        String raw = new String(response.bytes, StandardCharsets.UTF_8).trim();
        if (kind.equals("special")) return rows;
        if (kind.equals("js")) raw = match(raw, "(?s)^\\s*var\\s+newest\\s*=\\s*(\\[.*])\\s*;?\\s*$");
        if (kind.equals("baidu")) raw = match(raw, "(?s)<!--s-data:(.*?)-->");
        if (kind.equals("ifeng")) raw = match(raw, "(?s)var\\s+allData\\s*=\\s*(\\{.*?\\});");
        if (raw.isEmpty()) return rows;
        Object data = new JSONTokener(raw).nextValue();
        if (kind.equals("board")) {
            Object boards = getField(data, "boards");
            if (!(boards instanceof JSONArray array)) return rows;
            for (int i = 0; i < array.length(); i++) {
                JSONObject board = array.optJSONObject(i);
                if (board == null || !feed.optString("rows").equals(board.optString("platform"))) continue;
                JSONArray items = board.optJSONArray("items");
                if (items == null) break;
                for (int k = 0; k < items.length(); k++) {
                    JSONObject item = items.optJSONObject(k);
                    if (item != null) add(rows, base, item.optString("title"), item.optString("url"),
                        board.optString("fetched_at"), "", "", "");
                }
                break;
            }
            return rows;
        }
        Object list = getField(data, feed.optString("rows", "data"));
        if (!(list instanceof JSONArray array)) return rows;
        for (int i = 0; i < array.length(); i++) {
            JSONObject row = array.optJSONObject(i);
            if (row == null) continue;
            String id = feed.optString("id");
            if (id.equals("baidu") && row.optBoolean("isTop")) continue;
            if (id.equals("wallstreetcn-news") && ("theme".equals(row.optString("resource_type")) || "ad".equals(row.optString("resource_type")))) continue;
            if (id.equals("cls-telegraph") && row.optInt("is_ad") != 0) continue;
            if (id.equals("zhihu-daily") && row.optInt("type") != 0) continue;
            String title = field(row, feed.optString("title", "title"), false);
            String url = field(row, feed.optString("link", "mobileUrl,url"), true);
            if (feed.optString("mode").equals("itlist")) {
                String newsId = field(row, "newsid,newsId,id", false);
                url = newsId.matches("\\d{7,10}") ? "https://m.ithome.com/html/" + newsId + ".htm" : "";
            }
            String description = field(row, feed.optString("description", "desc"), false);
            String actual = feed.optString("mode").equals("brief") ? description : "";
            add(rows, base, title, url, field(row, feed.optString("time"), false),
                field(row, feed.optString("image", "cover"), false), description, actual);
        }
        return rows;
    }

    public static Detail detail(Row row) {
        String title = clean(row.title);
        String full = clean(row.fullText);
        if (!full.equals(title) && !full.trim().isEmpty()) {
            String additional = full.startsWith(title) ? full.substring(title.length()).replaceFirst("^[：:】\\s]+", "") : full;
            if (additional.length() >= 38 && !looksRestricted(additional)) {
                return new Detail("正文", full, row.image, "公开接口快讯正文", row.url);
            }
        }
        try {
            String itEndpoint = itArticleEndpoint(row.url);
            if (!itEndpoint.isEmpty()) {
                Response response = get(itEndpoint);
                if (response.code == 200) {
                    Element detail = Jsoup.parse(new ByteArrayInputStream(response.bytes), null, itEndpoint, Parser.xmlParser())
                        .selectFirst("detail");
                    if (detail != null) {
                        Document doc = Jsoup.parse(detail.text(), row.url);
                        return readBody(doc.body(), row, row.url, true, true);
                    }
                }
            }
            if (row.url.startsWith("https://daily.zhihu.com/story/") || row.url.startsWith("https://daily.zhihu.com/news/")) {
                String id = row.url.replaceFirst("^.*?/(?:story|news)/(\\d+).*$", "$1");
                if (id.matches("\\d+")) {
                    Response response = get("https://daily.zhihu.com/api/4/news/" + id);
                    if (response.code == 200) {
                        JSONObject payload = new JSONObject(new String(response.bytes, StandardCharsets.UTF_8));
                        Document doc = Jsoup.parse(payload.optString("body"), row.url);
                        return readBody(doc.body(), row, row.url, true, true);
                    }
                }
            }
            Response response = get(row.url);
            if (response.code != 200) return new Detail("仅链接", "", "", "详情 HTTP " + response.code, response.url);
            Document document = Jsoup.parse(new ByteArrayInputStream(response.bytes), null, response.url);
            if (response.url.contains("passport.weibo.cn") || AUTH_GATE.matcher(document.title()).find()) {
                return new Detail("仅链接", "", "", "详情要求认证", response.url);
            }
            if (APP_GATE.matcher(document.body().text()).find()) {
                return new Detail("需下载 App", "", "", "页面要求打开 App 查看完整内容", response.url);
            }
            Detail best = new Detail("仅链接", "", "", "详情未找到可读正文", response.url);
            for (Element element : document.select(selectorsFor(response.url))) {
                Detail candidate = readBody(element, row, response.url, false, !detailSelector(response.url).isEmpty() && element.is(detailSelector(response.url)));
                if (candidate.kind.equals("正文") && candidate.text.length() > best.text.length()) best = candidate;
            }
            return best;
        } catch (Exception failure) {
            return new Detail("仅链接", "", "", "详情 " + failure.getClass().getSimpleName(), row.url);
        }
    }

        private static String selectorsFor(String url) {
        String source = detailSelector(url);
        return source.isEmpty() ? BODY_SELECTORS : source + ", " + BODY_SELECTORS;
    }

    private static String detailSelector(String url) {
        String host = URI.create(url).getHost();
        if (host == null) return "";
        if (host.endsWith(".thepaper.cn")) return "[class*=normalContentWrap]";
        if (host.endsWith("sputniknews.cn")) return ".article__body";
        if (host.endsWith("freebuf.com")) return ".artical-body, .content-body";
        if (host.endsWith("guokr.com")) return "[class*=StyledContent], [class*=ArticleContent]";
        if (host.endsWith("gelonghui.com")) return ".article-with-html";
        if (host.endsWith("hupu.com")) return "[class*=main-post-info]";
        if (host.endsWith("chongbuluo.com") || host.endsWith("52pojie.cn") || host.endsWith("hostloc.com")) return "td.t_f";
        if (host.endsWith("163.com")) return ".post_body, .post_text, #content";
        if (host.endsWith("solidot.org")) return ".p_mainnew, .talk_time";
        if (host.endsWith("dgtle.com")) return ".whale_news_detail-article-content";
        return "";
    }

    private static Detail readBody(Element original, Row row, String url, boolean api, boolean knownBody) {
        Element element = original.clone();
        String content = element.text();
        if (APP_GATE.matcher(content).find() || AUTH_GATE.matcher(content).find()) {
            return new Detail("需下载 App", "", "", "正文要求打开 App 或认证", url);
        }
        element.select("script,style,noscript,iframe,nav,footer,header,aside,button,.advert,.ad,.comments,.recommend,.share,.actions,.toolbar").remove();
        List<String> paragraphs = new ArrayList<>();
        for (Element p : element.select("p,blockquote,pre,.article__text")) {
            String value = p.text().trim();
            if (value.length() >= 18 && !paragraphs.contains(value)) paragraphs.add(value);
        }
        String text = String.join("\n\n", paragraphs);
        String summary = clean(row.summary);
        if ((api || knownBody) && text.length() < element.text().length() / 2) text = element.text();
        if (PREVIEW_GATE.matcher(text).find() || text.length() < (api ? 45 : knownBody ? 105 : 135) || (!api && !knownBody && paragraphs.size() < 2)
            || (!api && !summary.trim().isEmpty() && (text.equals(summary) || (summary.length() >= 50 && text.length() <= summary.length() + 15)))) {
            return new Detail("仅链接", "", "", "详情只有标题、摘要或内容不足", url);
        }
        String image = row.image;
        for (Element photo : element.select("img[data-src],img[src]")) {
            String source = photo.hasAttr("data-src") ? photo.absUrl("data-src") : photo.absUrl("src");
            if (source.startsWith("https://") && !source.contains("/_next/static/")) {
                image = source;
                break;
            }
        }
        return new Detail("正文", text, image, api ? "公开正文接口" : "公开网页正文", url);
    }

    private static String itArticleEndpoint(String url) {
        try {
            URI uri = URI.create(url);
            if (uri.getHost() == null || !uri.getHost().matches("(?i)(?:www\\.|m\\.)?ithome\\.com")) return "";
            Matcher pc = IT_PC.matcher(uri.getPath());
            if (pc.matches()) return "https://api.ithome.com/xml/newscontent/" + pc.group(1) + pc.group(2) + "/" + pc.group(3) + ".xml";
            Matcher mobile = IT_MOBILE.matcher(uri.getPath());
            if (mobile.matches()) return "https://api.ithome.com/xml/newscontent/" + mobile.group(1) + "/" + mobile.group(2) + ".xml";
        } catch (IllegalArgumentException ignored) {}
        return "";
    }

    private static boolean looksRestricted(String text) {
        return APP_GATE.matcher(text).find() || AUTH_GATE.matcher(text).find() || PREVIEW_GATE.matcher(text).find();
    }

    private static void add(List<Row> rows, String base, String title, String url, String time,
                            String image, String summary, String full) {
        title = clean(title);
        url = address(base, url);
        image = address(base, image);
        if (!title.trim().isEmpty() && !url.trim().isEmpty()) {
            rows.add(new Row(title, url, time, image, clean(summary), full));
        }
    }

    private static String match(String input, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(input);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String elementValue(Element root, String spec) {
        if (spec.isEmpty()) return "";
        String[] parts = spec.split("@", 2);
        Element selected = parts[0].isEmpty() || parts[0].equals(":self") ? root : root.selectFirst(parts[0]);
        return selected == null ? "" : parts.length == 2 ? selected.attr(parts[1]) : selected.text();
    }

    private static String field(Object row, String choices, boolean url) {
        for (String spec : choices.split(",")) {
            if (spec.isEmpty()) continue;
            Matcher tokens = PART.matcher(spec);
            if (tokens.find()) {
                StringBuffer out = new StringBuffer();
                boolean complete = true;
                do {
                    Object value = getField(row, tokens.group(1));
                    if (value == null || value == JSONObject.NULL || value.toString().trim().isEmpty()) {
                        complete = false;
                        break;
                    }
                    String replacement = value.toString();
                    if (url) replacement = encode(replacement);
                    tokens.appendReplacement(out, Matcher.quoteReplacement(replacement));
                } while (tokens.find());
                if (complete) return tokens.appendTail(out).toString();
            } else {
                Object value = getField(row, spec);
                if (value != null && value != JSONObject.NULL && !(value instanceof JSONObject) && !(value instanceof JSONArray)
                    && !value.toString().trim().isEmpty()) return value.toString();
            }
        }
        return "";
    }

    private static Object getField(Object node, String path) {
        if (path.equals("$")) return node;
        for (String component : path.split("\\.")) {
            if (node instanceof JSONObject json) node = json.opt(component);
            else if (node instanceof JSONArray array && component.matches("\\d+")) node = array.opt(Integer.parseInt(component));
            else return null;
        }
        return node;
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static String formatUrl(String endpoint) {
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        date.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        return endpoint.replace("{today}", date.format(new Date())).replace("{now}", Long.toString(System.currentTimeMillis()));
    }

    private static String address(String base, String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        try {
            String resolved = new URL(new URL(base), Parser.unescapeEntities(raw.trim(), true)).toString();
            return resolved.startsWith("https://") ? resolved : resolved.startsWith("http://") ? "https://" + resolved.substring(7) : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String clean(String html) {
        return html.indexOf('<') >= 0 || html.indexOf('&') >= 0 ? Jsoup.parse(html).text().trim() : html.trim();
    }

    private static Response get(String address) throws IOException {
        if (!address.startsWith("https://")) throw new IOException("需要 HTTPS");
        HttpURLConnection request = (HttpURLConnection) new URL(address).openConnection();
        request.setConnectTimeout(4_500);
        request.setReadTimeout(5_500);
        request.setRequestProperty("User-Agent", "NewsNow TV/0.1");
        URI uri = URI.create(address);
        if (uri.getHost() != null && (uri.getHost().endsWith(".qq.com") || uri.getHost().endsWith(".douban.com"))) {
            request.setRequestProperty("Accept", "application/json, text/html, */*");
        }
        try {
            int code = request.getResponseCode();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (code == 200) {
                try (InputStream stream = request.getInputStream()) {
                    byte[] buffer = new byte[8192];
                    for (int count; (count = stream.read(buffer)) != -1;) {
                        if (bytes.size() + count > 4 * 1024 * 1024) break;
                        bytes.write(buffer, 0, count);
                    }
                }
            }
            return new Response(code, bytes.toByteArray(), request.getContentType(), request.getURL().toString());
        } finally {
            request.disconnect();
        }
    }
}
