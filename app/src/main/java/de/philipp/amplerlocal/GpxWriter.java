package de.philipp.amplerlocal;

import java.io.IOException;
import java.io.Writer;
import java.time.Instant;

final class GpxWriter {
    private final Writer out;
    private int segment=-1;
    GpxWriter(Writer out) { this.out=out; }
    void start(long ride) throws IOException {
        out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Ampler Local\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>Ampler Fahrt "+ride+"</name>\n");
    }
    void point(int current,long millis,double lat,double lon,double alt) throws IOException {
        if(current!=segment) {
            if(segment>=0) out.write("</trkseg>\n");
            out.write("<trkseg>\n"); segment=current;
        }
        out.write("<trkpt lat=\""+lat+"\" lon=\""+lon+"\">");
        if(Double.isFinite(alt)) out.write("<ele>"+alt+"</ele>");
        out.write("<time>"+Instant.ofEpochMilli(millis)+"</time></trkpt>\n");
    }
    void end() throws IOException { if(segment>=0) out.write("</trkseg>"); out.write("</trk></gpx>\n"); out.flush(); }
}
