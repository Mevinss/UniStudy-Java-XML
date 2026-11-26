package kz.unistudy.app;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.*;
import android.net.*;
import android.os.*;
import android.widget.*;
import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;

/** Native OSM map. A fixed geocoded address is never used as the user's location. */
public final class MapActivity extends Activity implements LocationListener {
    // Yandex geocoding verified 2026-11-24; source retained in MAP_SETUP.md.
    static final double ADDRESS_LAT=51.159896, ADDRESS_LON=71.465239;
    private MapView map;
    private Marker userMarker;
    private TextView status;
    private LocationManager manager;
    private boolean waiting;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable timeout=()->{stopLocation();status.setText("Орналасу анықталмады. Ашық жерге шығып, қайта көріңіз.");};
    @Override public void onCreate(Bundle saved){super.onCreate(saved);
        Configuration.getInstance().setUserAgentValue("UniStudy/"+BuildConfig.VERSION_NAME+" (kz.unistudy.app)");
        Configuration.getInstance().setOsmdroidBasePath(new java.io.File(getCacheDir(),"maps"));
        Configuration.getInstance().setOsmdroidTileCache(new java.io.File(getCacheDir(),"maps/tiles"));
        setContentView(R.layout.activity_map);LinearLayout root=findViewById(R.id.map_root);Ui.insets(root);
        map=findViewById(R.id.address_map);status=findViewById(R.id.map_status);map.setTileSource(TileSourceFactory.MAPNIK);map.setMultiTouchControls(true);map.getController().setZoom(17.0);
        Marker address=new Marker(map);address.setIcon(getDrawable(R.drawable.ic_address_pin));address.setPosition(new GeoPoint(ADDRESS_LAT,ADDRESS_LON));address.setTitle("Біздің мекенжай");address.setSnippet("Астана қаласы, Пушкина көшесі, 11");address.setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_BOTTOM);map.getOverlays().add(address);recenter();
        findViewById(R.id.map_back).setOnClickListener(v->finish());findViewById(R.id.map_address).setOnClickListener(v->recenter());findViewById(R.id.map_me).setOnClickListener(v->locate());
        ConnectivityManager connectivity=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);NetworkCapabilities caps=connectivity==null?null:connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        if(caps==null||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))status.setText("Интернет жоқ. Бұрын сақталған карта ғана көрінуі мүмкін. Мекенжай белгісі сақталады.");
    }
    private void recenter(){map.getController().setZoom(17.0);map.getController().animateTo(new GeoPoint(ADDRESS_LAT,ADDRESS_LON));}
    private boolean allowed(){return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    private void locate(){stopLocation();if(!allowed()){requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},704);return;}
        manager=(LocationManager)getSystemService(LOCATION_SERVICE);if(manager==null){status.setText("Геолокация қолжетімсіз.");return;}
        boolean gps=manager.isProviderEnabled(LocationManager.GPS_PROVIDER),network=manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        if(!gps&&!network){status.setText("GPS өшірулі. Құрылғы параметрлерінде орналасуды қосыңыз.");new android.app.AlertDialog.Builder(this).setMessage("GPS / орналасуды қосып, қайта көріңіз.").setPositiveButton("Параметрлер",(d,w)->startActivity(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))).setNegativeButton("Жабу",null).show();return;}
        try {waiting=true;int providers=0;if(gps&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED){manager.requestLocationUpdates(LocationManager.GPS_PROVIDER,0,0,this,Looper.getMainLooper());providers++;}if(network){manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,0,0,this,Looper.getMainLooper());providers++;}if(providers==0){stopLocation();status.setText("Дәл орналасуға рұқсат беріңіз немесе желілік орналасуды қосыңыз.");return;}status.setText("Менің орналасқан жерім анықталуда…");handler.postDelayed(timeout,25000);}catch(SecurityException e){stopLocation();status.setText("Орналасуға рұқсат берілмеді.");}}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){super.onRequestPermissionsResult(request,permissions,grants);if(request==704){if(allowed())locate();else status.setText("Рұқсат берілмеді. Мекенжай картасы қолжетімді; GPS үшін «Менің орным» батырмасын қайта басыңыз.");}}
    @Override public void onLocationChanged(Location location){if(!waiting||location==null)return;long age=(SystemClock.elapsedRealtimeNanos()-location.getElapsedRealtimeNanos())/1000000;if(age<0||age>30000)return;stopLocation();if(userMarker!=null)map.getOverlays().remove(userMarker);userMarker=new Marker(map);userMarker.setPosition(new GeoPoint(location.getLatitude(),location.getLongitude()));userMarker.setTitle("Менің орналасқан жерім");userMarker.setSnippet("Дәлдік: "+Math.round(location.getAccuracy())+" м");android.graphics.drawable.Drawable icon=getDrawable(R.drawable.nav_profile);icon.setTint(android.graphics.Color.parseColor("#14B8A6"));userMarker.setIcon(icon);map.getOverlays().add(userMarker);map.getController().animateTo(userMarker.getPosition());map.invalidate();status.setText("GPS орны анықталды · дәлдік "+Math.round(location.getAccuracy())+" м. Бұл мекенжай белгісінен бөлек.");}
    private void stopLocation(){waiting=false;handler.removeCallbacks(timeout);if(manager!=null)manager.removeUpdates(this);}
    @Override protected void onResume(){super.onResume();if(map!=null)map.onResume();}
    @Override protected void onPause(){stopLocation();if(map!=null)map.onPause();super.onPause();}
    @Override protected void onDestroy(){stopLocation();if(map!=null)map.onDetach();super.onDestroy();}
    @Override public void onProviderDisabled(String provider){if(waiting)status.setText("Орналасу қызметі өшірілді. GPS-ті қосып, қайта көріңіз.");}
    @Override public void onProviderEnabled(String provider){}
    @Override public void onStatusChanged(String provider,int state,Bundle extras){}
}
