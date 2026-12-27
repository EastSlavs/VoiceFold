package cn.voicefold.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

class Ui {
    static final int INK=0xff162440, MUTED=0xff62718a, ACCENT=0xff3856d9, LIGHT=0xffeef2ff,
        WHITE=Color.WHITE,BG=0xfff3f5fa,LINE=0xffe9edf5,TEAL=0xff007962;
    static final int MATCH=-1,WRAP=-2;
    final Context c;
    Ui(Context context){c=context;}
    int dp(float n){return (int)(c.getResources().getDisplayMetrics().density*n+.5f);}
    LinearLayout row(){LinearLayout v=new LinearLayout(c);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    LinearLayout col(){LinearLayout v=new LinearLayout(c);v.setOrientation(LinearLayout.VERTICAL);return v;}
    void pad(View v,int l,int t,int r,int b){v.setPadding(dp(l),dp(t),dp(r),dp(b));}
    LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h));}
    void add(LinearLayout box,View v,int w,int h){box.addView(v,lp(w,h));}
    void grow(LinearLayout box,View v){box.addView(v,new LinearLayout.LayoutParams(0,WRAP,1));}
    void gap(LinearLayout box,int amount){add(box,new Space(c),box.getOrientation()==LinearLayout.HORIZONTAL?amount:1,box.getOrientation()==LinearLayout.HORIZONTAL?1:amount);}
    void rule(LinearLayout box){View thin=new View(c);thin.setBackgroundColor(LINE);box.addView(thin,new LinearLayout.LayoutParams(MATCH,Math.max(1,dp(.7f))));}
    TextView txt(String s,float sp,int color,boolean bold) {
        TextView v=new TextView(c);v.setText(s);v.setTextSize(TypedValue.COMPLEX_UNIT_SP,sp);v.setTextColor(color);
        v.setIncludeFontPadding(false);v.setGravity(Gravity.CENTER_VERTICAL);
        if(bold)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL),Typeface.BOLD);
        return v;
    }
    void single(TextView v){v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.END);}
    GradientDrawable round(int color,float radius){
        GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radius));return shape;
    }
    void paint(View v,Drawable d){v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x240a2774),d,null));}
    void button(View v, int color,int radius){paint(v,round(color,radius));}
    TextView action(String s,int fg,int color){
        TextView v=txt(s,14,fg,true);v.setGravity(Gravity.CENTER);pad(v,12,8,12,8);v.setMinHeight(dp(40));button(v,color,13);
        return v;
    }
    LinearLayout card(){
        LinearLayout v=col();v.setBackground(round(WHITE,21));pad(v,17,1,17,1);return v;
    }
    class Mark extends View {
        Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        int kind,color;
        Mark(int k,int col){super(c);kind=k;color=col;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void path(Canvas g,float...p){
            Path q=new Path();q.moveTo(p[0],p[1]);for(int i=2;i<p.length;i+=2)q.lineTo(p[i],p[i+1]);g.drawPath(q,pen);
        }
        protected void onDraw(Canvas g){
            super.onDraw(g);int save=g.save();
            g.translate(getPaddingLeft(),getPaddingTop());
            g.scale((getWidth()-getPaddingLeft()-getPaddingRight())/24f,(getHeight()-getPaddingTop()-getPaddingBottom())/24f);
            pen.setStrokeWidth(1.85f);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
            pen.setColor(color);pen.setStyle(Paint.Style.STROKE);
            switch(kind){
                case 0: path(g,9,5,16,12,9,19);break;
                case 1:
                    path(g,2,9,2,6,4,4,9,4,12,7,20,7,22,9,22,18,20,20,4,20,2,18,2,9,22,9);break;
                case 2:
                    g.drawCircle(12,12,9,pen);g.drawLine(12,11,12,16,pen);pen.setStrokeWidth(2.5f);g.drawPoint(12,7.5f,pen);break;
                case 3:
                    g.drawLine(12,3,12,15,pen);path(g,7,10,12,15,17,10);path(g,3,15,3,19,5,21,19,21,21,19,21,15);break;
                case 4:
                    path(g,4,7,8,7);path(g,12,7,20,7);g.drawCircle(10,7,2,pen);path(g,4,17,12,17);path(g,16,17,20,17);g.drawCircle(14,17,2,pen);break;
                case 5: path(g,4,12,10,18,20,6);break;
                case 6: path(g,6,3,20,12,6,21,6,3);break;
                case 7:
                    pen.setStrokeWidth(2.5f);path(g,3,10,3,14);path(g,7.5f,6,7.5f,18);
                    path(g,12,2,12,22);path(g,16.5f,8,16.5f,16);path(g,21,5,21,19);break;
                default:path(g,12,4,12,20);path(g,4,12,20,12);
            }
            g.restoreToCount(save);
        }
    }
    Mark icon(int type,int fg){return new Mark(type,fg);}
    class Wave extends View {
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        Wave(){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        protected void onDraw(Canvas g){
            int w=getWidth(),h=getHeight();
            pen.setStrokeWidth(dp(3.1f));pen.setStrokeCap(Paint.Cap.ROUND);
            int n=Math.max(2,w/dp(5.4f));
            for(int i=0;i<n;i++){
                float t=i/(float)n;
                double swell=0.55*Math.exp(-Math.pow(6*(t-.77),2))+0.36*Math.exp(-Math.pow(7*(t-.34),2));
                float length=(float)(h*(.024+swell*(.42+.42*Math.pow(Math.sin(i*4.34+0.4),2))));
                float x=(i+.5f)*w/n;
                pen.setColor(i%6==0?0xffbdfaf7:0xffddf5ff);pen.setAlpha((int)(45+148*t));
                g.drawLine(x,.5f*h-length,x,.5f*h+length,pen);
            }
        }
    }
}
