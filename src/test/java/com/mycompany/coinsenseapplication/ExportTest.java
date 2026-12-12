package com.mycompany.coinsenseapplication;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.util.List;
import java.util.zip.ZipFile;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExportTest {
    @TempDir Path folder;

    @Test void exportsAreReadable() throws Exception {
        List<List<Object>> data = List.of(List.of("Income report", "MYR"),
                List.of("Salary", new BigDecimal("1200.52")), List.of("=1+1", "Quoted \"notes\""));
        Path csv = folder.resolve("report.csv");
        Path pdf = folder.resolve("report.pdf");
        Path excel = folder.resolve("report.xlsx");
        DataFiles.export(csv, "CSV", data);
        DataFiles.export(pdf, "PDF", data);
        DataFiles.export(excel, "Excel", data);
        assertTrue(Files.readString(csv).contains("\"'=1+1\""));
        try (var document = Loader.loadPDF(pdf.toFile())) {
            assertTrue(new PDFTextStripper().getText(document).contains("1200.52"));
        }
        try (var zip = new ZipFile(excel.toFile())) {
            var sheet = zip.getEntry("xl/worksheets/sheet1.xml");
            assertNotNull(sheet);
            assertTrue(new String(zip.getInputStream(sheet).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                    .contains("1200.52"));
        }
    }
}
