package io.promptkeyboard;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import android.text.InputType;

final class Ui {
    final Context c;
    final Appearance.Palette colors;
    Ui(Context base,Appearance.Mode mode){
        boolean systemDark=(base.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        colors=Appearance.palette(mode,systemDark);
        // Bind native controls/dialogs to the explicit theme, not the host application's theme.
        c=new ContextThemeWrapper(base,colors.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
    }
    @SuppressWarnings("deprecation") // Legacy bar colors below Android 15; system insets are themed on 15+.
    void styleBars(Window window,boolean activity){
        if(window==null)return;
        if(activity)window.setBackgroundDrawable(new ColorDrawable(colors.bg));
        if(android.os.Build.VERSION.SDK_INT<35){
            if(activity)window.setStatusBarColor(colors.surface);
            window.setNavigationBarColor(colors.bg);
        }
        window.getDecorView();
        WindowInsetsController controller=window.getInsetsController();
        if(controller!=null){
            int mask=WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if(activity)mask|=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
            controller.setSystemBarsAppearance(colors.dark?0:mask,mask);
        }
    }
    int dp(float x){return Math.round(x*c.getResources().getDisplayMetrics().density);}
    GradientDrawable shape(int color,int stroke,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;}
    LinearLayout column(){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    void gap(LinearLayout l,int d){Space s=new Space(c);l.addView(s,new LinearLayout.LayoutParams(l.getOrientation()==LinearLayout.VERTICAL?1:dp(d),l.getOrientation()==LinearLayout.VERTICAL?dp(d):1));}
    void add(LinearLayout parent,View child){parent.addView(child,new LinearLayout.LayoutParams(-1,-2));}
    void weight(LinearLayout parent,View child){parent.addView(child,new LinearLayout.LayoutParams(0,-2,1));}
    TextView text(String t,int size,int color,boolean bold){TextView v=new TextView(c);v.setText(t);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    TextView heading(String t){return text(t,19,colors.text,true);}
    TextView small(String t){return text(t,12,colors.muted,false);}
    TextView button(String t,boolean primary,Runnable action){
        TextView v=text(t,14,primary?colors.onPrimary:colors.text,true);v.setGravity(Gravity.CENTER);v.setMinHeight(dp(44));v.setPadding(dp(10),dp(8),dp(10),dp(8));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(colors.ripple),shape(primary?colors.primary:colors.surface,primary?0:colors.border,primary?24:11),null));
        v.setClickable(true);v.setFocusable(true);v.setOnClickListener(x->action.run());return v;
    }
    TextView tab(String title,boolean active,Runnable click){
        TextView v=button(title,false,click);
        if(active){v.setTextColor(colors.onSelected);v.setBackground(new RippleDrawable(ColorStateList.valueOf(colors.ripple),shape(colors.selected,0,11),null));}
        return v;
    }
    LinearLayout preview(String label,String text,int color){
        LinearLayout l=column();l.setBackground(shape(color,colors.border,12));l.setPadding(dp(12),dp(12),dp(12),dp(12));
        add(l,small(label));gap(l,6);add(l,text(text,15,colors.text,false));return l;
    }
    LinearLayout card(String label,String body,int color,Runnable click){
        LinearLayout l=column();l.setPadding(dp(12),dp(11),dp(12),dp(11));l.setBackground(shape(color,colors.border,12));
        add(l,text(label,14,colors.text,true));if(body!=null&&!body.isEmpty()){gap(l,4);add(l,text(body,13,colors.muted,false));}
        l.setMinimumHeight(dp(64));if(click!=null){l.setClickable(true);l.setFocusable(true);l.setOnClickListener(v->click.run());}return l;
    }
    EditText field(String hint,String value,boolean secret,boolean multi){
        EditText e=new EditText(c);e.setTextColor(colors.text);e.setHintTextColor(colors.muted);e.setTextSize(15);e.setHint(hint);e.setText(value);
        int type=InputType.TYPE_CLASS_TEXT;
        if(secret)type|=InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        else if(multi)type|=InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        else type|=InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        e.setInputType(type);e.setSingleLine(!multi);
        if(secret)e.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());e.setMinHeight(dp(multi?112:52));e.setPadding(dp(12),dp(10),dp(12),dp(10));
        e.setBackground(shape(colors.bg,colors.border,12));e.setSaveEnabled(false);if(secret)e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return e;
    }
    CheckBox checkBox(String label,boolean checked){
        CheckBox box=new CheckBox(c);box.setText(label);box.setTextColor(colors.text);box.setChecked(checked);
        box.setButtonTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
            new int[]{colors.primary,colors.muted}));return box;
    }
    ProgressBar progress(){
        ProgressBar spinner=new ProgressBar(c);spinner.setIndeterminateTintList(ColorStateList.valueOf(colors.primary));return spinner;
    }
    void labeled(LinearLayout l,String label,EditText e){add(l,small(label));gap(l,4);add(l,e);gap(l,12);}
    void pair(LinearLayout l,View a,View b){LinearLayout r=row();weight(r,a);gap(r,8);weight(r,b);add(l,r);gap(l,8);}
    void line(LinearLayout l,String title,String desc){add(l,card(title,desc,colors.surface,null));gap(l,10);}
}
