package com.weather.service1.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Client RSS 2.0 của báo điện tử (chỉ dùng trong job nền). Mỗi &lt;item&gt; lấy title, link, pubDate, mô tả (bỏ thẻ HTML) và ảnh
 * thu nhỏ (&lt;img&gt; đầu tiên trong description, hoặc &lt;enclosure url&gt;, &lt;image&gt;, &lt;thumb&gt;). Chỉ nhận đường dẫn
 * http/https. Bộ phân tích XML tắt DOCTYPE / thực thể ngoài (chống XXE). Lỗi mạng / định dạng -> ném RuntimeException.
 */
@Slf4j
@Component
public class NewsFeedClient {

    private static final Pattern IMG_SRC = Pattern.compile("<img[^>]+src\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile("<[^>]*>");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    /** pubDate kiểu "Wed, 02 Dec 2026 20:00:00 +07:00" (múi giờ có dấu ":", không đúng RFC 1123). */
    private static final DateTimeFormatter COLON_OFFSET =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss XXX", Locale.ENGLISH);

    private final RestClient http;

    public NewsFeedClient(@Qualifier("newsRestClient") RestClient http) {
        this.http = http;
    }

    /** Một bài trong RSS. summary / imageUrl / publishedAt có thể null. */
    public record Item(String title, String link, String summary, String imageUrl, Instant publishedAt) {
    }

    public List<Item> fetch(String url) {
        byte[] body = http.get().uri(URI.create(url)).retrieve().body(byte[].class);
        if (body == null || body.length == 0) {
            return List.of();
        }
        return parse(gunzipIfNeeded(body));
    }

    /** Một số báo (vd. Nhân Dân) trả gzip kể cả khi không gửi Accept-Encoding: giải nén khi gặp chữ ký gzip 1F 8B. */
    static byte[] gunzipIfNeeded(byte[] body) {
        if (body.length < 2 || (body[0] & 0xff) != 0x1f || (body[1] & 0xff) != 0x8b) {
            return body;
        }
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("RSS gzip không giải nén được: " + e.getMessage(), e);
        }
    }

    /** Phân tích RSS (đọc từ byte để bộ phân tích tự lấy encoding trong khai báo XML). Bỏ item thiếu tiêu đề / đường dẫn hợp lệ. */
    public List<Item> parse(byte[] xml) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            DocumentBuilder builder = f.newDocumentBuilder();
            NodeList items = builder.parse(new ByteArrayInputStream(xml)).getElementsByTagName("item");
            List<Item> out = new ArrayList<>();
            for (int i = 0; i < items.getLength(); i++) {
                Element item = (Element) items.item(i);
                String title = clean(text(item, "title"));
                String link = httpUrl(text(item, "link"));
                if (title == null || link == null) {
                    continue;
                }
                String description = text(item, "description");
                out.add(new Item(title, link, clean(description), image(item, description), date(text(item, "pubDate"))));
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("RSS không đọc được: " + e.getMessage(), e);
        }
    }

    private static String image(Element item, String description) {
        if (description != null) {
            Matcher m = IMG_SRC.matcher(description);
            if (m.find() && httpUrl(m.group(1)) != null) {
                return httpUrl(m.group(1));
            }
        }
        NodeList enclosures = item.getElementsByTagName("enclosure");
        for (int i = 0; i < enclosures.getLength(); i++) {
            String url = httpUrl(((Element) enclosures.item(i)).getAttribute("url"));
            if (url != null) {
                return url;
            }
        }
        String image = httpUrl(text(item, "image"));
        return image != null ? image : httpUrl(text(item, "thumb"));
    }

    /** Văn bản của phần tử con trực tiếp đầu tiên tên {@code name}; null nếu không có. */
    private static String text(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.ELEMENT_NODE && name.equals(n.getNodeName())) {
                String t = n.getTextContent();
                return t == null ? null : t.trim();
            }
        }
        return null;
    }

    /** Bỏ thẻ HTML, giải vài thực thể thường gặp, gộp khoảng trắng; null nếu rỗng. */
    static String clean(String html) {
        if (html == null) {
            return null;
        }
        String s = TAG.matcher(html).replaceAll(" ")
                .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
        s = SPACES.matcher(s).replaceAll(" ").trim();
        return s.isEmpty() ? null : s;
    }

    private static String httpUrl(String url) {
        if (url == null) {
            return null;
        }
        String u = url.trim().replace("&amp;", "&");
        return u.startsWith("https://") || u.startsWith("http://") ? u : null;
    }

    private static Instant date(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        for (DateTimeFormatter f : List.of(DateTimeFormatter.RFC_1123_DATE_TIME, COLON_OFFSET)) {
            try {
                return ZonedDateTime.parse(text.trim(), f).toInstant();
            } catch (DateTimeParseException ignored) {
                // thử định dạng tiếp theo
            }
        }
        log.debug("pubDate không đọc được: {}", text);
        return null;
    }
}
