package com.weather.simulation.component;

import com.weather.simulation.constant.DataConstants;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Iterator;
import java.util.List;

/**
 * Ghi một bảng dữ liệu ra file .xlsx bằng Apache POI SXSSF (ghi luồng: chỉ giữ {@code windowSize} dòng trong bộ nhớ):
 * dòng tiêu đề đậm, cố định (freeze pane), bật auto filter; ô thời gian (Instant) đổi sang giờ địa phương {@code zone} với
 * định dạng {@link DataConstants#EXCEL_DATE_FORMAT}; số ghi dạng số; null để trống.
 */
@Component
public class XlsxExportWriter {

    /** Kết quả ghi: số dòng dữ liệu đã ghi và có bị cắt do vượt maxRows không. */
    public record Result(long rows, boolean truncated) {
    }

    /**
     * Ghi {@code rows} (mỗi phần tử là giá trị các cột theo thứ tự {@code headers}) vào {@code file}, tối đa {@code maxRows}
     * dòng dữ liệu.
     */
    public Result write(Path file, String sheetName, List<String> headers, Iterator<Object[]> rows, ZoneId zone,
                        long maxRows, int windowSize) throws IOException {
        SXSSFWorkbook wb = new SXSSFWorkbook(Math.max(10, windowSize));
        try {
            wb.setCompressTempFiles(true);
            SXSSFSheet sheet = wb.createSheet(WorkbookUtil.createSafeSheetName(sheetName));
            CellStyle headerStyle = headerStyle(wb);
            CellStyle dateStyle = wb.createCellStyle();
            dateStyle.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat(DataConstants.EXCEL_DATE_FORMAT));

            Row header = sheet.createRow(0);
            for (int c = 0; c < headers.size(); c++) {
                Cell cell = header.createCell(c);
                cell.setCellValue(headers.get(c));
                cell.setCellStyle(headerStyle);
                sheet.setColumnWidth(c, DataConstants.EXCEL_COLUMN_WIDTH);
            }
            sheet.createFreezePane(0, 1);

            long written = 0;
            boolean truncated = false;
            while (rows.hasNext()) {
                Object[] values = rows.next();
                if (written >= maxRows) {
                    truncated = true;
                    break;
                }
                Row row = sheet.createRow((int) written + 1);
                for (int c = 0; c < headers.size() && c < values.length; c++) {
                    setCell(row, c, values[c], zone, dateStyle);
                }
                written++;
            }
            sheet.setAutoFilter(new CellRangeAddress(0, (int) Math.max(written, 1), 0, Math.max(0, headers.size() - 1)));

            Files.createDirectories(file.toAbsolutePath().getParent());
            try (OutputStream out = Files.newOutputStream(file)) {
                wb.write(out);
            }
            return new Result(written, truncated);
        } finally {
            wb.dispose();
            wb.close();
        }
    }

    private static void setCell(Row row, int c, Object value, ZoneId zone, CellStyle dateStyle) {
        if (value == null) {
            return;
        }
        Cell cell = row.createCell(c);
        if (value instanceof Instant t) {
            cell.setCellValue(LocalDateTime.ofInstant(t, zone));
            cell.setCellStyle(dateStyle);
        } else if (value instanceof Number n) {
            cell.setCellValue(n.doubleValue());
        } else if (value instanceof Boolean b) {
            cell.setCellValue(b);
        } else {
            cell.setCellValue(String.valueOf(value));
        }
    }

    private static CellStyle headerStyle(SXSSFWorkbook wb) {
        Font font = wb.createFont();
        font.setBold(true);
        CellStyle style = wb.createCellStyle();
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setBorderBottom(BorderStyle.THIN);
        return style;
    }
}
