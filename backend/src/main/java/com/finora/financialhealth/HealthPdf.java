package com.finora.financialhealth;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.*;

final class HealthPdf {
  private HealthPdf() {}

  // Both renderers use the original observation, policy and decimal calculations.
  static List<String> lines(YearMonth period, JsonNode report, boolean khmer) {
    var score=report.path("result");
    var input=report.path("observation");
    String unavailable = khmer ? "មិនមាន" : "Unavailable";
    var lines = new ArrayList<String>();
    lines.add(khmer ? "Finora | សុខភាពហិរញ្ញវត្ថុ" : "Finora | Financial Health");
    lines.add((khmer ? "របាយការណ៍ប្រចាំខែ | " : "Monthly report | ") + period);
    lines.add((khmer ? "ពិន្ទុ៖ " : "Score: ") + score.path("score").asText(unavailable) + " / 100");
    lines.add((khmer ? "ស្ថានភាព៖ " : "Status: ") + term(score.path("status").asText(), khmer)
        + (khmer ? "   កម្រិតទំនុកចិត្ត៖ " : "   Confidence: ") + term(score.path("confidence").asText(), khmer));
    lines.add((khmer ? "ទិន្នន័យគ្របដណ្ដប់៖ " : "Coverage: ") + score.path("coverage").asText()
        + (khmer ? "%   រូបិយប័ណ្ណ៖ " : "%   Currency: ") + input.path("currency").asText());
    lines.add((khmer ? "រយៈពេលសង្កេត៖ " : "Observed period: ") + input.path("start").asText()
        + (khmer ? " ដល់ " : " to ") + input.path("end").asText());
    lines.add((khmer ? "គោលការណ៍៖ " : "Policy: ") + report.path("version").asText());
    lines.add((khmer ? "ថ្ងៃគណនា៖ " : "Calculated: ") + report.path("calculatedAt").asText());
    lines.add("");
    for (var component : score.path("components")) {
      lines.add(term(component.path("code").asText(), khmer).replace('_', ' ') + "   "
          + component.path("score").asText(unavailable) + (khmer ? " / 100   ទម្ងន់៖ " : " / 100   Weight: ")
          + component.path("weight").asText() + "%");
    }
    lines.add("");
    var figures=input.path("inputs");
    lines.add((khmer ? "ចំណូលដែលមានសិទ្ធិ៖ " : "Eligible income: ")+figures.path("income").asText(unavailable));
    lines.add((khmer ? "ចំណាយដែលមានសិទ្ធិ៖ " : "Eligible expenses: ")+figures.path("expenses").asText(unavailable));
    if (!figures.path("income").isNull() && !figures.path("expenses").isNull()) {
      var income=new java.math.BigDecimal(figures.path("income").asText());
      var expenses=new java.math.BigDecimal(figures.path("expenses").asText());
      var surplus=income.subtract(expenses);
      var rate=HealthPolicy.percent(surplus,income);
      lines.add((khmer ? "អតិរេកដែលបានកត់ត្រា៖ " : "Recorded surplus: ")+surplus.toPlainString());
      lines.add((khmer ? "អត្រាសន្សំដែលបានកត់ត្រា៖ " : "Recorded savings rate: ")+(rate==null?unavailable:display(rate)+"%"));
    }
    var coverage=report.path("emergency").path("months");
    if(!coverage.isNull()) lines.add((khmer ? "រយៈពេលបម្រុងបន្ទាន់៖ " : "Emergency coverage: ")+display(new java.math.BigDecimal(coverage.asText()))+(khmer ? " ខែ" : " months"));
    lines.add("");
    lines.add((khmer ? "សូចនាករសុខុមាលភាពផ្ទាល់ខ្លួនសម្រាប់ពិចារណា និងរៀបចំផែនការប៉ុណ្ណោះ។" : "Personal wellness indicator. For reflection and planning only."));
    return lines;
  }

  private static String term(String code, boolean khmer) {
    if (!khmer) return code;
    return switch (code) {
      case "AVAILABLE" -> "អាចប្រើបាន";
      case "COLLECTING_DATA" -> "កំពុងប្រមូលទិន្នន័យ";
      case "INSUFFICIENT_DATA" -> "ទិន្នន័យមិនគ្រប់គ្រាន់";
      case "PRELIMINARY" -> "បឋម";
      case "HIGH" -> "ខ្ពស់";
      case "MEDIUM" -> "មធ្យម";
      case "LOW" -> "ទាប";
      case "SAVINGS" -> "ទម្លាប់សន្សំ";
      case "SPENDING" -> "វិន័យចំណាយ";
      case "CASH_FLOW" -> "សុខភាពលំហូរសាច់ប្រាក់";
      case "CONSISTENCY" -> "ភាពទៀងទាត់ផ្នែកហិរញ្ញវត្ថុ";
      case "DEBT" -> "ការគ្រប់គ្រងបំណុល";
      case "EMERGENCY" -> "ការត្រៀមសម្រាប់គ្រាបន្ទាន់";
      default -> code;
    };
  }

  static byte[] render(YearMonth period,JsonNode report) {
    var lines = lines(period, report, false);
    var content=new StringBuilder("BT /F1 13 Tf 54 738 Td 22 TL\n");
    for(var line:lines) content.append('(').append(line.replace("\\","\\\\").replace("(","\\(").replace(")","\\)")).append(") Tj T*\n");
    content.append("ET\n");
    var objects=List.of("<< /Type /Catalog /Pages 2 0 R >>","<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        "<< /Length "+content.length()+" >>\nstream\n"+content+"endstream");
    var out=new ByteArrayOutputStream();
    write(out,"%PDF-1.4\n");
    var offsets=new ArrayList<Integer>();
    for(int i=0;i<objects.size();i++) {
      offsets.add(out.size());
      write(out,(i+1)+" 0 obj\n"+objects.get(i)+"\nendobj\n");
    }
    int xref=out.size();
    write(out,"xref\n0 6\n0000000000 65535 f \n");
    offsets.forEach(offset->write(out,String.format(Locale.ROOT,"%010d 00000 n \n",offset)));
    write(out,"trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF\n");
    return out.toByteArray();
  }

  private static String display(java.math.BigDecimal value) {
    return value.setScale(2,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
  }

  private static void write(ByteArrayOutputStream out,String value) {
    out.writeBytes(value.getBytes(StandardCharsets.US_ASCII));
  }
}
