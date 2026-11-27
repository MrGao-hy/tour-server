package com.tour.server.utils;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 轻量 Excel(xls) 导出工具，与旧系统 poi 5.1.0 HSSFWorkbook 方案一致。
 * 直接生成字节数组，便于 Controller 写入 HttpServletResponse。
 */
public final class ExcelExporter {

    private ExcelExporter() {}

    /**
     * @param headers 表头（有序）：列名 -> 数据字段名
     * @param rows    数据行，每行是 字段名 -> 值
     */
    public static byte[] export(Map<String, String> headers, List<Map<String, Object>> rows) {
        try (Workbook workbook = new HSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            Sheet sheet = workbook.createSheet("用户数据");

            // 表头
            Row headerRow = sheet.createRow(0);
            int col = 0;
            for (String label : headers.keySet()) {
                headerRow.createCell(col++).setCellValue(label);
            }

            // 数据
            int rowNum = 1;
            for (Map<String, Object> data : rows) {
                Row row = sheet.createRow(rowNum++);
                int cellNum = 0;
                for (String field : headers.values()) {
                    Cell cell = row.createCell(cellNum++);
                    Object value = data.get(field);
                    cell.setCellValue(value == null ? "" : value.toString());
                }
            }

            // 自适应列宽
            for (int i = 0; i < headers.size(); i++) {
                sheet.autoSizeColumn(i);
            }

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("生成 Excel 失败", e);
        }
    }

    /** 便捷构造有序表头 */
    public static Map<String, String> headers(String... labelFieldPairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < labelFieldPairs.length; i += 2) {
            map.put(labelFieldPairs[i], labelFieldPairs[i + 1]);
        }
        return map;
    }
}
