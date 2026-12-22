package io.promptkeyboard;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import android.text.InputType;

final class Ui {
    static final int BG=0xfff6f7f9, TEXT=0xff1c2530, MUTED=0xff657180, BORDER=0xffdce1e7, PURPLE=0xff6550a5, SELECTED=0xffeae6f5, GREEN=0xffe6f0eb;
    final Context c;
    Ui(Context c){this.c=c;}
    int dp(float x){return Math.round(x*c.getResources().getDisplayMetrics().density);}
    GradientDrawable shape(int color,int stroke,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;}
    LinearLayout column(){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    void gap(LinearLayout l,int d){Space s=new Space(c);l.addView(s,new LinearLayout.LayoutParams(l.getOrientation()==LinearLayout.VERTICAL?1:dp(d),l.getOrientation()==LinearLayout.VERTICAL?dp(d):1));}
    void add(LinearLayout parent,View child){parent.addView(child,new LinearLayout.LayoutParams(-1,-2));}
    void weight(LinearLayout parent,View child){parent.addView(child,new LinearLayout.LayoutParams(0,-2,1));}
    TextView text(String t,int size,int color,boolean bold){TextView v=new TextView(c);v.setText(t);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    TextView heading(String t){return text(t,19,TEXT,true);}
    TextView small(String t){return text(t,12,MUTED,false);}
    TextView button(String t,boolean primary,Runnable action){
        TextView v=text(t,14,primary?Color.WHITE:TEXT,true);v.setGravity(Gravity.CENTER);v.setMinHeight(dp(44));v.setPadding(dp(10),dp(8),dp(10),dp(8));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x20000000),shape(primary?PURPLE:Color.WHITE,primary?0:BORDER,primary?24:11),null));
        v.setClickable(true);v.setFocusable(true);v.setOnClickListener(x->action.run());return v;
    }
    TextView tab(String title,boolean active,Runnable click){
        TextView v=button(title,false,click);
        if(active){v.setTextColor(0xff504568);v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x20000000),shape(SELECTED,0,11),null));}
        return v;
    }
    LinearLayout preview(String label,String text,int color){
        LinearLayout l=column();l.setBackground(shape(color,BORDER,12));l.setPadding(dp(12),dp(12),dp(12),dp(12));
        add(l,small(label));gap(l,6);add(l,text(text,15,TEXT,false));return l;
    }
    LinearLayout card(String label,String body,int color,Runnable click){
        LinearLayout l=column();l.setPadding(dp(12),dp(11),dp(12),dp(11));l.setBackground(shape(color,BORDER,12));
        add(l,text(label,14,TEXT,true));if(body!=null&&!body.isEmpty()){gap(l,4);add(l,text(body,13,MUTED,false));}
        l.setMinimumHeight(dp(64));if(click!=null){l.setClickable(true);l.setFocusable(true);l.setOnClickListener(v->click.run());}return l;
    }
    EditText field(String hint,String value,boolean secret,boolean multi){
        EditText e=new EditText(c);e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setTextSize(15);e.setHint(hint);e.setText(value);
        int type=InputType.TYPE_CLASS_TEXT;
        if(secret)type|=InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        else if(multi)type|=InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        else type|=InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        e.setInputType(type);e.setSingleLine(!multi);
        if(secret)e.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());e.setMinHeight(dp(multi?112:52));e.setPadding(dp(12),dp(10),dp(12),dp(10));
        e.setBackground(shape(BG,BORDER,12));e.setSaveEnabled(false);if(secret)e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return e;
    }
    void labeled(LinearLayout l,String label,EditText e){add(l,small(label));gap(l,4);add(l,e);gap(l,12);}
    void pair(LinearLayout l,View a,View b){LinearLayout r=row();weight(r,a);gap(r,8);weight(r,b);add(l,r);gap(l,8);}
    void line(LinearLayout l,String title,String desc){add(l,card(title,desc,Color.WHITE,null));gap(l,10);}
}
