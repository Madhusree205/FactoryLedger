package com.nitt.orderaudit.service;

import java.util.List;

/** A report as plain data: the same object feeds the screen, CSV, Excel and PDF exports. */
public record ReportTable(String title, List<String> columns, List<List<Object>> rows) {}
