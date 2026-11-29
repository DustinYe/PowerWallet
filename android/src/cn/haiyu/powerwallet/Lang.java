package cn.haiyu.powerwallet;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.os.*;
import java.util.*;

/** Localize presentation while preserving canonical helper protocol and status comparisons. */
public final class Lang {
    public static String language(Context c){
        if(Build.VERSION.SDK_INT>=33){
            LocaleList locales=c.getSystemService(LocaleManager.class).getApplicationLocales();
            if(!locales.isEmpty())return "zh".equals(locales.get(0).getLanguage())?"zh":"en";
            return "zh".equals(Locale.getDefault().getLanguage())?"zh":"en";
        }
        String stored=c.getSharedPreferences("appearance",0).getString("language","");
        return stored.isEmpty()?("zh".equals(Locale.getDefault().getLanguage())?"zh":"en"):stored;
    }
    public static Context wrap(Context c){
        Configuration config=new Configuration(c.getResources().getConfiguration());
        config.setLocales(LocaleList.forLanguageTags("zh".equals(language(c))?"zh-CN":"en"));
        return c.createConfigurationContext(config);
    }
    public static String text(Context c,CharSequence value){
        if(value==null)return "";String text=value.toString();
        if(!"en".equals(language(c)))return text;
        Resources resources=wrap(c).getResources();
        for(Map.Entry<String,Integer> entry:TranslationKeys.IDS.entrySet())
            if(text.contains(entry.getKey()))text=text.replace(entry.getKey(),resources.getString(entry.getValue()));
        return text.replace("（","(").replace("）",")");
    }
    public static void choose(Activity activity,String code){
        String previous=language(activity);
        activity.getSharedPreferences("appearance",0).edit().putString("language",code).apply();
        activity.getSystemService(NotificationManager.class).cancel(42);
        if(Build.VERSION.SDK_INT>=33)activity.getSystemService(LocaleManager.class).setApplicationLocales(LocaleList.forLanguageTags("zh".equals(code)?"zh-CN":"en"));
        else if(!code.equals(previous))activity.recreate();
    }
    public static AlertDialog.Builder dialog(Context c){return new LocalizedBuilder(c);}
    private static final class LocalizedBuilder extends AlertDialog.Builder {
        LocalizedBuilder(Context c){super(c);}
        @Override public AlertDialog.Builder setTitle(CharSequence value){return super.setTitle(text(getContext(),value));}
        @Override public AlertDialog.Builder setMessage(CharSequence value){return super.setMessage(text(getContext(),value));}
        @Override public AlertDialog.Builder setPositiveButton(CharSequence value,DialogInterface.OnClickListener listener){return super.setPositiveButton(text(getContext(),value),listener);}
        @Override public AlertDialog.Builder setNegativeButton(CharSequence value,DialogInterface.OnClickListener listener){return super.setNegativeButton(text(getContext(),value),listener);}
    }
}
