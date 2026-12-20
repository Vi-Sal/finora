import { PDFDocument } from "pdf-lib";
import { api } from "../../services/api";

// Use the browser's Khmer shaping engine. Keep the report in memory only.
export async function downloadKhmerReport(period: string) {
  const font = '44px "Noto Sans Khmer Variable", sans-serif';
  const [lines, fonts] = await Promise.all([
    api<string[]>('/financial-health/reports/' + period + '/khmer-lines'),
    document.fonts.load(font, "សុខភាពហិរញ្ញវត្ថុ"),
  ]);
  if (!fonts.length) throw new Error("Missing Khmer font");
  const canvas = document.createElement("canvas");
  canvas.width = 1836;
  canvas.height = 2376;
  const ctx = canvas.getContext("2d")!;
  ctx.fillStyle = "#fff";
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  lines.forEach((line, i) => {
    ctx.fillStyle = i < 2 ? "#1756aa" : "#162c48";
    ctx.font = i === 0 ? 'bold 62px "Noto Sans Khmer Variable", sans-serif' : font;
    ctx.fillText(line, 120, 160 + i * 82, canvas.width - 240);
  });
  const pdf = await PDFDocument.create();
  const image = await pdf.embedPng(canvas.toDataURL());
  pdf.addPage([612, 792]).drawImage(image, {width:612, height:792});
  const bytes = await pdf.save();
  const link = document.createElement("a");
  link.href = URL.createObjectURL(new Blob([new Uint8Array(bytes)], {type:"application/pdf"}));
  link.download = 'finora-health-' + period + '-km.pdf';
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 30000);
}
