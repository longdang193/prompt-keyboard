package io.promptkeyboard;

/** A single appearance preference and semantic, contrast-checked palettes for both surfaces. */
final class Appearance {
    enum Mode {
        SYSTEM("System","Follow Android’s light or dark setting."),
        LIGHT("Light","Always use the light appearance."),
        DARK("Dark","Always use the dark appearance.");
        final String label,description;
        Mode(String label,String description){this.label=label;this.description=description;}
        static Mode fromSaved(String value){
            if(value!=null)for(Mode mode:values())if(mode.name().equals(value))return mode;
            return SYSTEM;
        }
        boolean isDark(boolean systemDark){return this==DARK||(this==SYSTEM&&systemDark);}
    }
    static final class Palette {
        final boolean dark;
        final int bg,surface,text,muted,border,primary,onPrimary,selected,onSelected,success,ripple;
        private Palette(boolean dark,int bg,int surface,int text,int muted,int border,int primary,int onPrimary,int selected,int onSelected,int success,int ripple){
            this.dark=dark;this.bg=bg;this.surface=surface;this.text=text;this.muted=muted;this.border=border;
            this.primary=primary;this.onPrimary=onPrimary;this.selected=selected;this.onSelected=onSelected;this.success=success;this.ripple=ripple;
        }
    }
    private static final Palette LIGHT=new Palette(false,0xfff6f7f9,0xffffffff,0xff1c2530,0xff586575,0xffdce1e7,
        0xff6550a5,0xffffffff,0xffeae6f5,0xff504568,0xffe6f0eb,0x20000000);
    private static final Palette DARK=new Palette(true,0xff181b22,0xff232832,0xffeef0f4,0xffb9c3d2,0xff596476,
        0xffb9a7f2,0xff241a3e,0xff3b3155,0xffe8ddff,0xff233d33,0x25ffffff);
    static Palette palette(Mode mode,boolean systemDark){return mode.isDark(systemDark)?DARK:LIGHT;}
    private Appearance(){}
}
