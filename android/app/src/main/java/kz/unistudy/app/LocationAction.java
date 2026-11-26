package kz.unistudy.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;

/** Compatibility entry point; MapActivity owns all foreground location requests. */
final class LocationAction {
    private final MainActivity host;
    LocationAction(MainActivity host){this.host=host;}
    void start(){host.startActivity(new Intent(host,MapActivity.class));}
    void stop(){/* MapActivity stops location updates in its own lifecycle. */}
    void permissionResult(){
        boolean allowed=host.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED||host.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;
        if(allowed)start();
        else new AlertDialog.Builder(host).setTitle("Менің орналасқан жерім").setMessage("Орналасуға рұқсат берілмеді. Мекенжай картасы GPS рұқсатынсыз қолжетімді.").setPositiveButton("Картаны ашу",(d,w)->start()).setNegativeButton("Жабу",null).show();
    }
}
