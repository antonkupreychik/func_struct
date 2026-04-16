package ru.sfera.platform.func_struct_cost.service;

import com.ibm.icu.text.Transliterator;
import org.springframework.stereotype.Service;
import ru.sfera.platform.func_struct_cost.model.dto.FuncStructCostReport;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;


@Service
public class PluginExcelFileNameService {

    public static final String FAIL_FILE_NAME = "Шаблон";
    public static final String START_FILE_NAME = "Расчет";
    private static final String XLSX_FILE_FORMAT = ".xlsx";

    public String getResultFileName(FuncStructCostReport report) {
        var resulText = report.fileName();
        return !resulText.isBlank() ? generateName(resulText) : generateName(START_FILE_NAME);
    }

    public String generateName(String text) {
        return String.format("attachment; filename=%s; filename*=UTF-8''%s",
            transliterate(text).replaceAll("[^\\x20-\\x7E]", "_").concat(XLSX_FILE_FORMAT),
            encodeFileName(text).concat(XLSX_FILE_FORMAT)
        );
    }

    private String encodeFileName(String fileName) {
        return URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private String transliterate(String text) {
        var rules =
            "Ч > ch; " +
                "ч > ch; " +
                "::NFD; " +
                "::Latin; " +
                "::NFC;";

        return Transliterator
            .createFromRules("CustomCyrillicLatin", rules, Transliterator.FORWARD)
            .transliterate(text);
    }

}
