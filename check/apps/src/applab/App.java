package applab;

public class App extends android.app.Application {
    @Override
    public void onCreate() {
        super.onCreate();
        if (getPackageName().endsWith(".slow")) {
            android.os.SystemClock.sleep(6000); // a heavy app's cold start on a slow phone
        }
    }
}
