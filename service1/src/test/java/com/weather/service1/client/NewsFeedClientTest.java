package com.weather.service1.client;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Đọc RSS: hai kiểu pubDate, ảnh từ description / enclosure / image, bỏ đường dẫn không phải http(s), chặn DOCTYPE (XXE). */
class NewsFeedClientTest {

    private final NewsFeedClient client = new NewsFeedClient(null);

    private List<NewsFeedClient.Item> parse(String xml) {
        return client.parse(xml.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void doc_tieu_de_mo_ta_anh_va_ngay_dang() {
        List<NewsFeedClient.Item> items = parse("""
                <?xml version="1.0" encoding="UTF-8"?>
                <rss version="2.0"><channel><title>Thời tiết</title>
                <item>
                  <title>Dự báo thời tiết ngày 2/12</title>
                  <link>https://example.vn/bai-1.html</link>
                  <description><![CDATA[<a href="https://example.vn/bai-1.html"><img src="https://img.example.vn/1.jpg?a=1&b=2"/></a>Nam Bộ &amp; Tây Nguyên có mưa.]]></description>
                  <pubDate>Wed, 02 Dec 2026 08:44:08 +0700</pubDate>
                </item>
                <item>
                  <title>Bản tin chiều</title>
                  <link>https://example.vn/bai-2.html</link>
                  <description>Không có ảnh trong mô tả</description>
                  <enclosure type="image/jpeg" url="https://img.example.vn/2.jpg?w=1&amp;h=0"/>
                  <pubDate>Wed, 02 Dec 2026 20:00:00 +07:00</pubDate>
                </item>
                <item>
                  <title>Bài có thẻ image</title>
                  <link>https://example.vn/bai-3.html</link>
                  <image>https://img.example.vn/3.jpg</image>
                </item>
                </channel></rss>
                """);
        assertThat(items).hasSize(3);
        NewsFeedClient.Item first = items.get(0);
        assertThat(first.title()).isEqualTo("Dự báo thời tiết ngày 2/12");
        assertThat(first.summary()).isEqualTo("Nam Bộ & Tây Nguyên có mưa.");
        assertThat(first.imageUrl()).isEqualTo("https://img.example.vn/1.jpg?a=1&b=2");
        assertThat(first.publishedAt()).isEqualTo(Instant.parse("2026-12-02T01:44:08Z"));
        assertThat(items.get(1).imageUrl()).isEqualTo("https://img.example.vn/2.jpg?w=1&h=0");
        assertThat(items.get(1).publishedAt()).isEqualTo(Instant.parse("2026-12-02T13:00:00Z"));
        assertThat(items.get(2).imageUrl()).isEqualTo("https://img.example.vn/3.jpg");
        assertThat(items.get(2).publishedAt()).isNull();
        assertThat(items.get(2).summary()).isNull();
    }

    @Test
    void bo_bai_thieu_tieu_de_hoac_duong_dan_khong_phai_http() {
        List<NewsFeedClient.Item> items = parse("""
                <rss><channel>
                <item><title>Hợp lệ</title><link>http://example.vn/a</link>
                  <description><![CDATA[<img src="javascript:alert(1)">Mô tả]]></description></item>
                <item><title>Link lạ</title><link>javascript:alert(1)</link></item>
                <item><title></title><link>https://example.vn/b</link></item>
                </channel></rss>
                """);
        assertThat(items).hasSize(1);
        assertThat(items.get(0).link()).isEqualTo("http://example.vn/a");
        assertThat(items.get(0).imageUrl()).isNull();
        assertThat(items.get(0).summary()).isEqualTo("Mô tả");
    }

    @Test
    void giai_nen_khi_bao_tra_gzip() throws Exception {
        String xml = "<rss><channel><item><title>Thời tiết</title><link>https://example.vn/g</link></item></channel></rss>";
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream gz = new java.util.zip.GZIPOutputStream(out)) {
            gz.write(xml.getBytes(StandardCharsets.UTF_8));
        }
        byte[] plain = NewsFeedClient.gunzipIfNeeded(out.toByteArray());
        assertThat(client.parse(plain)).extracting(NewsFeedClient.Item::title).containsExactly("Thời tiết");
        byte[] raw = xml.getBytes(StandardCharsets.UTF_8);
        assertThat(NewsFeedClient.gunzipIfNeeded(raw)).isSameAs(raw);
    }

    @Test
    void chan_doctype_va_thuc_the_ngoai() {
        assertThatThrownBy(() -> parse("""
                <?xml version="1.0"?>
                <!DOCTYPE rss [<!ENTITY xxe SYSTEM "file:///etc/hosts">]>
                <rss><channel><item><title>&xxe;</title><link>https://example.vn/x</link></item></channel></rss>
                """)).isInstanceOf(IllegalStateException.class);
    }
}
