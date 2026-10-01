package com.weather.service1.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.convert.DefaultDbRefResolver;
import org.springframework.data.mongodb.core.convert.DefaultMongoTypeMapper;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;

import java.util.List;

/**
 * Ánh xạ model <-> document của weather_db. Thay hai bean mặc định của Spring Boot (cùng cách tạo), chỉ khác:
 * <ul>
 *   <li>không ghi {@code _class}: weather_db là DB dùng chung theo hợp đồng, dữ liệu hiện có không có _class,
 *       document mới phải giữ đúng hình dạng cũ;</li>
 *   <li>đọc số 0/1 vào trường Boolean (vd. metrics.isDay do service khác / script ghi dạng int): khác 0 = true.</li>
 * </ul>
 */
@Configuration
public class MongoConfig {

    @Bean
    public MongoCustomConversions mongoCustomConversions() {
        return new MongoCustomConversions(List.of(NumberToBooleanConverter.INSTANCE));
    }

    /** Giống bean mặc định của Spring Boot, chỉ không ghi _class. */
    @Bean
    public MappingMongoConverter mappingMongoConverter(MongoDatabaseFactory factory, MongoMappingContext context,
                                                       MongoCustomConversions conversions) {
        MappingMongoConverter converter = new MappingMongoConverter(new DefaultDbRefResolver(factory), context);
        converter.setCustomConversions(conversions);
        converter.setTypeMapper(new DefaultMongoTypeMapper(null));
        return converter;
    }

    /**
     * isDay lưu dạng số (validator cho phép int): khác 0 = true, như bản đọc Document trước đây. Chỉ áp dụng khi đọc vào Boolean.
     * BẮT BUỘC có @ReadingConverter: thiếu annotation thì Spring đăng ký cả chiều ghi Number -> Boolean.
     */
    @ReadingConverter
    enum NumberToBooleanConverter implements Converter<Number, Boolean> {
        INSTANCE;

        @Override
        public Boolean convert(Number source) {
            return source.intValue() != 0;
        }
    }
}
