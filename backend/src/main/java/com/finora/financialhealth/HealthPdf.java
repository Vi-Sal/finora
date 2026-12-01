package com.finora.financialhealth;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.*;

final class HealthPdf {
  private HealthPdf() {}

  static byte[] render(YearMonth period,JsonNode report) {
    var score=report.path("result");
    var input=report.path("observation");
    List<String> lines=new ArrayList<>(List.of("Finora | Financial Health", "Monthly report | "+period,
        "Score: "+score.path("score").asText("Unavailable")+" / 100",
        "Status: "+score.path("status").asText()+"   Confidence: "+score.path("confidence").asText(),
        "Coverage: "+score.path("coverage").asText()+"%   Currency: "+input.path("currency").asText(),
        "Observed period: "+input.path("start").asText()+" to "+input.path("end").asText(),
        "Policy: "+report.path("version").asText(), "Calculated: "+report.path("calculatedAt").asText(), ""));
    for (var component:score.path("components")) lines.add(component.path("code").asText().replace('_',' ')+"   "+
        component.path("score").asText("Unavailable")+" / 100   Weight: "+component.path("weight").asText()+"%");
    lines.add("");
    var figures=input.path("inputs");
    lines.add("Eligible income: "+figures.path("income").asText("Unavailable"));
    lines.add("Eligible expenses: "+figures.path("expenses").asText("Unavailable"));
    if (!figures.path("income").isNull() && !figures.path("expenses").isNull()) {
      var income=new java.math.BigDecimal(figures.path("income").asText());
      var expenses=new java.math.BigDecimal(figures.path("expenses").asText());
      var surplus=income.subtract(expenses);
      var rate=HealthPolicy.percent(surplus,income);
      lines.add("Recorded surplus: "+surplus.toPlainString());
      lines.add("Recorded savings rate: "+(rate==null?"Unavailable":display(rate)+"%"));
    }
    var coverage=report.path("emergency").path("months");
    if(!coverage.isNull()) lines.add("Emergency coverage: "+display(new java.math.BigDecimal(coverage.asText()))+" months");
    lines.add("");
    lines.add("Personal wellness indicator. For reflection and planning only.");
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
