package com.weather.service1.model;

/**
 * Kết luận mưa trong một khung giờ đi làm (trường verdict của API); ngưỡng ở app.advisory.commute.*.
 * Message dịch theo khóa {@code advisory.commute.<dry|maybe|rain>} (đối số {0} = khung giờ, {1} = % khả năng mưa,
 * {2} = lượng mưa mm).
 */
public enum CommuteVerdict {
    DRY("advisory.commute.dry"),
    MAYBE("advisory.commute.maybe"),
    RAIN("advisory.commute.rain");

    private final String messageKey;

    CommuteVerdict(String messageKey) {
        this.messageKey = messageKey;
    }

    public String messageKey() {
        return messageKey;
    }
}
