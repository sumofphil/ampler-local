package de.philipp.amplerlocal;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import java.util.List;
import java.util.Locale;

final class RideChart extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<double[]> first,second;
    private final int index;
    private final String xUnit;
    private final float density;
    static final int GREEN=0xff27634e, ORANGE=0xffaf551e;
    RideChart(Context c,List<double[]> first,List<double[]> second,int index,String xUnit,String description) {
        super(c); this.first=first; this.second=second; this.index=index; this.xUnit=xUnit;
        density=getResources().getDisplayMetrics().density;
        setContentDescription(description); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas); float left=43*density, right=getWidth()-12*density,top=13*density,bottom=getHeight()-25*density;
        double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY,end=0;
        for(List<double[]> set:java.util.Arrays.asList(first,second)) for(double[] p:set) {
            if(Double.isFinite(p[index])) { min=Math.min(min,p[index]); max=Math.max(max,p[index]); end=Math.max(end,p[1]); }
        }
        paint.setTextSize(11*density); paint.setColor(0xff506358);
        if(!Double.isFinite(min)) { canvas.drawText("Keine Messwerte",left,bottom/2,paint); return; }
        if(max-min<.2) { max+=.1; min=Math.max(0,min-.1); }
        end=Math.max(end,.01);
        for(int i=0;i<3;i++) {
            float y=bottom-(bottom-top)*i/2; double value=min+(max-min)*i/2;
            paint.setColor(0xffd3dcd1); paint.setStrokeWidth(density); canvas.drawLine(left,y,right,y,paint);
            paint.setColor(0xff506358); paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(String.format(Locale.GERMANY,"%.1f",value),left-4*density,y+3*density,paint);
        }
        paint.setTextAlign(Paint.Align.LEFT); canvas.drawText("0",left,bottom+16*density,paint);
        paint.setTextAlign(Paint.Align.RIGHT); canvas.drawText(String.format(Locale.GERMANY,"%.1f %s",end,xUnit),right,bottom+16*density,paint);
        paint.setTextAlign(Paint.Align.LEFT);
        drawSet(canvas,first,GREEN,left,right,top,bottom,min,max,end);
        drawSet(canvas,second,ORANGE,left,right,top,bottom,min,max,end);
    }
    private void drawSet(Canvas c,List<double[]> data,int color,float left,float right,float top,float bottom,double min,double max,double end) {
        paint.setColor(color); paint.setStrokeWidth(2*density);
        float lastX=0,lastY=0; double segment=Double.NaN;
        for(double[] point:data) {
            if(!Double.isFinite(point[index])) { segment=Double.NaN; continue; }
            float x=left+(float)(point[1]/end)*(right-left);
            float y=bottom-(float)((point[index]-min)/(max-min))*(bottom-top);
            if(segment==point[0]) c.drawLine(lastX,lastY,x,y,paint);
            c.drawCircle(x,y,1.8f*density,paint); lastX=x; lastY=y; segment=point[0];
        }
    }
}
