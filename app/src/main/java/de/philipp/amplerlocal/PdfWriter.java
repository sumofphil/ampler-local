package de.philipp.amplerlocal;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class PdfWriter {
    static void write(OutputStream target,List<String> lines) throws IOException {
        ByteArrayOutputStream content=new ByteArrayOutputStream();
        content.write("BT\n/F1 12 Tf\n40 790 Td\n14 TL\n".getBytes(StandardCharsets.US_ASCII));
        for(String line:lines) {
            String safe=line.replace("\\","\\\\").replace("(","\\(").replace(")","\\)");
            content.write(("("+safe+") Tj\nT*\n").getBytes(StandardCharsets.UTF_8));
        }
        content.write("ET\n".getBytes(StandardCharsets.US_ASCII));

        ByteArrayOutputStream pdf=new ByteArrayOutputStream();
        pdf.write("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII));
        List<Integer> offsets=new ArrayList<>();
        offsets.add(pdf.size()); pdf.write("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n".getBytes(StandardCharsets.US_ASCII));
        offsets.add(pdf.size()); pdf.write("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n".getBytes(StandardCharsets.US_ASCII));
        offsets.add(pdf.size()); pdf.write("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>\nendobj\n".getBytes(StandardCharsets.US_ASCII));
        offsets.add(pdf.size()); pdf.write(("4 0 obj\n<< /Length "+content.size()+" >>\nstream\n").getBytes(StandardCharsets.US_ASCII));
        pdf.write(content.toByteArray()); pdf.write("\nendstream\nendobj\n".getBytes(StandardCharsets.US_ASCII));
        offsets.add(pdf.size()); pdf.write("5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n".getBytes(StandardCharsets.US_ASCII));
        int xref=pdf.size();
        pdf.write("xref\n0 6\n0000000000 65535 f \n".getBytes(StandardCharsets.US_ASCII));
        for(int offset:offsets) pdf.write(String.format(java.util.Locale.ROOT,"%010d 00000 n \n",offset).getBytes(StandardCharsets.US_ASCII));
        pdf.write(("trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF\n").getBytes(StandardCharsets.US_ASCII));
        target.write(pdf.toByteArray());
    }
}
