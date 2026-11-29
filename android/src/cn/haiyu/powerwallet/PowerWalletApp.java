package cn.haiyu.powerwallet;

import android.app.*;
import android.os.Bundle;

public final class PowerWalletApp extends Application implements Application.ActivityLifecycleCallbacks {
    @Override protected void attachBaseContext(android.content.Context base){super.attachBaseContext(Lang.wrap(base));}
    private int started;
    private boolean checkOnResume;
    @Override public void onCreate(){super.onCreate();registerActivityLifecycleCallbacks(this);}
    @Override public void onActivityStarted(Activity a){if(started++==0)checkOnResume=true;}
    @Override public void onActivityStopped(Activity a){started=Math.max(0,started-1);}
    @Override public void onActivityResumed(Activity a){
        UpdateChecker.foreground(a);
        if(UpdateChecker.resumeInstall(a)){checkOnResume=false;return;}
        if(checkOnResume){checkOnResume=false;UpdateChecker.check(a,false);}
    }
    @Override public void onActivityCreated(Activity a,Bundle b){}
    @Override public void onActivityPaused(Activity a){UpdateChecker.paused(a);}
    @Override public void onActivitySaveInstanceState(Activity a,Bundle b){}
    @Override public void onActivityDestroyed(Activity a){}
}
