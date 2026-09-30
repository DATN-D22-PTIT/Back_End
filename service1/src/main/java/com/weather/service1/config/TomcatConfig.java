package com.weather.service1.config;

import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Tomcat: giữ nguyên "%2F" trong path (passthrough) thay vì từ chối bằng trang lỗi HTML của Tomcat,
 * để các mã đơn vị sai như "..%2F" đi tới controller và nhận ApiResponse 404/400 như mọi lỗi khác.
 * "%2F" không được giải mã thành "/" nên không ảnh hưởng việc định tuyến.
 */
@Configuration
public class TomcatConfig {

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> encodedSlashCustomizer() {
        return factory -> factory.addConnectorCustomizers(connector -> connector.setEncodedSolidusHandling("passthrough"));
    }
}
