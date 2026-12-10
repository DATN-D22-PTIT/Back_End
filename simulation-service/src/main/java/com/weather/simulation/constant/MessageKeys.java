package com.weather.simulation.constant;

/**
 * Khóa message i18n (đồng thời là mã lỗi trả cho client) của simulation-service; bản dịch nằm trong
 * i18n/messages.properties (vi) và i18n/messages_en.properties (en).
 */
public final class MessageKeys {

    public static final String FORBIDDEN = "error.forbidden";

    // --- Module 3: mô phỏng ---
    public static final String PARAM_UNKNOWN = "simulation.param.unknown";
    public static final String PARAM_OUT_OF_RANGE = "simulation.param.outOfRange";
    public static final String PERIOD_REQUIRED = "simulation.period.required";
    public static final String PERIOD_HOURS_INVALID = "simulation.period.hours.invalid";
    public static final String PERIOD_START_TOO_EARLY = "simulation.period.start.tooEarly";
    public static final String PERIOD_END_TOO_LATE = "simulation.period.end.tooLate";
    public static final String REGIONS_REQUIRED = "simulation.regions.required";
    public static final String REGIONS_TOO_MANY = "simulation.regions.tooMany";
    public static final String REGION_UNKNOWN = "simulation.region.unknown";
    public static final String ZONE_UNKNOWN = "simulation.zone.unknown";
    public static final String AREA_INVALID = "simulation.area.invalid";
    public static final String AREA_EMPTY = "simulation.area.empty";
    public static final String AREA_POLYGON_INVALID = "simulation.area.polygon.invalid";
    public static final String AREA_TOO_MANY = "simulation.area.tooMany";
    public static final String EVENT_NOT_FOUND = "simulation.event.notFound";
    public static final String EVENT_STRENGTH_OUT_OF_RANGE = "simulation.event.strength.outOfRange";
    public static final String EVENT_NOT_EDITABLE = "simulation.event.notEditable";
    public static final String SCENARIO_NOT_FOUND = "simulation.scenario.notFound";
    public static final String SESSION_NOT_FOUND = "simulation.session.notFound";
    public static final String SESSION_STATUS_INVALID = "simulation.session.status.invalid";
    public static final String SESSION_NOT_COMPLETED = "simulation.session.notCompleted";
    public static final String RESULT_NOT_FOUND = "simulation.result.notFound";
    public static final String MODEL_UNAVAILABLE = "simulation.model.unavailable";
    public static final String ENGINE_UNAVAILABLE = "simulation.engine.unavailable";
    public static final String QUEUE_FULL = "simulation.queue.full";
    public static final String RUN_FAILED = "simulation.run.failed";
    public static final String RUN_INTERRUPTED = "simulation.run.interrupted";
    public static final String RUN_ENGINE_ERROR = "simulation.run.engineError";
    public static final String RUN_EMPTY_RESULT = "simulation.run.emptyResult";
    public static final String EVALUATION_NO_OBSERVATIONS = "simulation.evaluation.no_observations";
    public static final String EVALUATION_NOT_FOUND = "simulation.evaluation.notFound";

    // --- Module 5: dữ liệu & model AI ---
    public static final String RANGE_INVALID = "data.range.invalid";
    public static final String RANGE_TOO_LARGE = "data.range.tooLarge";
    public static final String GRANULARITY_INVALID = "data.granularity.invalid";
    public static final String EXPORT_NOT_FOUND = "data.export.notFound";
    public static final String EXPORT_NOT_READY = "data.export.not_ready";
    public static final String EXPORT_FILE_MISSING = "data.export.fileMissing";
    public static final String EXPORT_METRIC_INVALID = "data.export.metric.invalid";
    public static final String EXPORT_SESSION_REQUIRED = "data.export.session.required";
    public static final String EXPORT_QUEUE_FULL = "data.export.queueFull";
    public static final String EXPORT_FAILED = "data.export.failed";
    public static final String EXPORT_INTERRUPTED = "data.export.interrupted";
    public static final String SOURCE_NOT_FOUND = "data.source.notFound";
    public static final String SOURCE_DUPLICATE = "data.source.duplicate";
    public static final String SOURCE_SYNC_UNSUPPORTED = "data.source.sync_unsupported";
    public static final String SOURCE_SYNC_FAILED = "data.source.sync_failed";
    public static final String SOURCE_IN_USE = "data.source.in_use";
    public static final String MODEL_NOT_FOUND = "data.model.notFound";
    public static final String MODEL_DUPLICATE = "data.model.duplicate";
    public static final String MODEL_ARTIFACT_LOCKED = "data.model.artifact_locked";
    public static final String MODEL_ARTIFACT_REQUIRED = "data.model.artifact_required";
    public static final String MODEL_DELETE_STATUS = "data.model.delete_status";
    public static final String MODEL_IN_USE = "data.model.in_use";

    private MessageKeys() {
    }
}
