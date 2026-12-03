package com.weather.service1;

import com.weather.service1.service.NewsService;
import com.weather.service1.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tin thời tiết: job đọc hai kênh RSS giả lập (VOH: kênh riêng thời tiết, lấy hết; Nhân Dân: kênh chung, lọc theo từ khóa),
 * bỏ bài quá 7 ngày, một kênh lỗi không làm hỏng kênh khác, API trả bài mới nhất trước.
 */
class NewsApiTest extends AbstractIntegrationTest {

    @Autowired
    NewsService newsService;

    @AfterEach
    void cleanup() {
        mongo.getCollection("news_articles").drop();
        STUB.newsFeeds.clear();
    }

    private static String rss(String... items) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><rss version=\"2.0\"><channel><title>t</title>"
                + String.join("", items) + "</channel></rss>";
    }

    private static String item(String title, String link, int hoursAgo, String image) {
        String date = ZonedDateTime.now().minusHours(hoursAgo).format(DateTimeFormatter.RFC_1123_DATE_TIME);
        String img = image == null ? "" : "<a href=\"" + link + "\"><img src=\"" + image + "\"/></a>";
        return "<item><title>" + title + "</title><link>" + link + "</link><description><![CDATA[" + img + "Mô tả " + title
                + "]]></description><pubDate>" + date + "</pubDate></item>";
    }

    @Test
    void doc_rss_loc_bai_thoi_tiet_va_tra_moi_nhat_truoc() throws Exception {
        STUB.newsFeeds.put("voh", rss(
                item("Miền Trung cảnh báo mưa lớn", "https://voh.example/1", 3, "https://img.example/1.jpg"),
                item("Nhiệt độ tháng 12 cao hơn trung bình", "https://voh.example/2", 1, null),
                item("Bài quá cũ", "https://voh.example/old", 24 * 10, null)));
        STUB.newsFeeds.put("nhandan", rss(
                item("Dự báo thời tiết đêm nay và ngày mai", "https://nd.example/1", 2, "https://img.example/2.jpg"),
                item("Phú Thọ đẩy mạnh bảo vệ môi trường", "https://nd.example/2", 1, null)));

        assertThat(newsService.runRefreshJob()).isEqualTo(3);
        // Chạy lại không nhân đôi bài (_id theo đường dẫn).
        assertThat(newsService.runRefreshJob()).isEqualTo(3);
        assertThat(mongo.getCollection("news_articles").countDocuments()).isEqualTo(3);

        mvc.perform(get("/api/v1/news/weather"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sources[0]").value("VOH"))
                .andExpect(jsonPath("$.data.sources[1]").value("Báo Nhân Dân"))
                .andExpect(jsonPath("$.data.fetchedAt").value(endsWith("+07:00")))
                .andExpect(jsonPath("$.data.items.length()").value(3))
                .andExpect(jsonPath("$.data.items[0].title").value("Nhiệt độ tháng 12 cao hơn trung bình"))
                .andExpect(jsonPath("$.data.items[0].imageUrl").value(nullValue()))
                .andExpect(jsonPath("$.data.items[1].title").value("Dự báo thời tiết đêm nay và ngày mai"))
                .andExpect(jsonPath("$.data.items[1].source").value("Báo Nhân Dân"))
                .andExpect(jsonPath("$.data.items[1].imageUrl").value("https://img.example/2.jpg"))
                .andExpect(jsonPath("$.data.items[1].summary").value("Mô tả Dự báo thời tiết đêm nay và ngày mai"))
                .andExpect(jsonPath("$.data.items[2].link").value("https://voh.example/1"))
                .andExpect(jsonPath("$.data.items[2].publishedAt").value(endsWith("+07:00")));

        mvc.perform(get("/api/v1/news/weather").param("limit", "1"))
                .andExpect(jsonPath("$.data.items.length()").value(1));
    }

    @Test
    void mot_kenh_loi_van_lay_duoc_kenh_con_lai() throws Exception {
        STUB.newsFeeds.put("voh", rss(item("Dự báo trong 3 ngày tới", "https://voh.example/3", 1, null)));
        // Không đặt "nhandan": stub trả 404.
        assertThat(newsService.runRefreshJob()).isEqualTo(1);

        mvc.perform(get("/api/v1/news/weather"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].source").value("VOH"));
    }

    @Test
    void chua_co_bai_tra_danh_sach_rong() throws Exception {
        mvc.perform(get("/api/v1/news/weather"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.fetchedAt").value(nullValue()));
    }
}
