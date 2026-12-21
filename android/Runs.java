package local.gpx.checks;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.*;
import java.text.SimpleDateFormat;
import java.util.*;

final class Runs extends SQLiteOpenHelper {
    static Runs instance;
    static Runs get(Context c) {
        if(instance==null)instance=new Runs(c.getApplicationContext());
        return instance;
    }
    int revision;
    private Runs(Context c){super(c,"runs.db",null,1);}
    public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE runs(id INTEGER PRIMARY KEY AUTOINCREMENT,started INTEGER,ms INTEGER,metres REAL,n INTEGER)");
        db.execSQL("CREATE TABLE fix(run INTEGER,n INTEGER,y REAL,x REAL,split INTEGER,PRIMARY KEY(run,n))");
    }
    public void onUpgrade(SQLiteDatabase db,int from,int to){}
    long record(long id,long start,long elapsed,Meter m,boolean split){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            if(id==0){
                android.content.ContentValues v=new android.content.ContentValues();
                v.put("started",start);
                id=db.insertOrThrow("runs",null,v);
            }
            db.execSQL("INSERT INTO fix VALUES(?,?,?,?,?)",new Object[]{id,m.points,m.lat,m.lon,split?1:0});
            db.execSQL("UPDATE runs SET ms=?,metres=?,n=? WHERE id=?",new Object[]{elapsed,m.metres,m.points,id});
            db.setTransactionSuccessful();
            revision++;
            return id;
        } finally {db.endTransaction();}
    }
    void finish(long id,long elapsed) {
        if(id>0) getWritableDatabase().execSQL("UPDATE runs SET ms=? WHERE id=?",new Object[]{elapsed,id});
        revision++;
    }
    void remove(long id){
        if(id<1 || RunService.live)return;
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            String[] k={Long.toString(id)};
            db.delete("fix","run=?",k);
            db.delete("runs","id=?",k);
            db.setTransactionSuccessful();revision++;
        }finally{db.endTransaction();}
    }
    // Return a local projection only. Raw GPS coordinates stay in private storage.
    String json(long selected) throws JSONException {
        SQLiteDatabase db=getReadableDatabase();
        JSONObject out=new JSONObject();
        JSONArray history=new JSONArray(),line=new JSONArray();
        SimpleDateFormat date=new SimpleDateFormat("MM-dd HH:mm",Locale.ROOT);
        long wanted=RunService.live?RunService.id:selected;
        int count=0;
        try(Cursor c=db.rawQuery("SELECT coalesce(sum(metres),0),count(*) FROM runs",null)){
            c.moveToFirst();out.put("total",c.getDouble(0));out.put("count",c.getInt(1));
        }
        try(Cursor c=db.rawQuery("SELECT id,started,ms,metres,n FROM runs ORDER BY id DESC LIMIT 30",null)){
            while(c.moveToNext()){
                long id=c.getLong(0);
                if(wanted==0&&!RunService.live)wanted=id;
                JSONArray item=new JSONArray().put(id).put(date.format(new Date(c.getLong(1))))
                    .put(c.getLong(2)).put(c.getDouble(3)).put(c.getInt(4));
                history.put(item);
                if(id==wanted){count=c.getInt(4);out.put("current",item);}
            }
        }
        if(count>0){
            int step=Math.max(1,(count+799)/800);
            String[] args={Long.toString(wanted),Integer.toString(step),Integer.toString(count)};
            try(Cursor c=db.rawQuery("SELECT y,x,split FROM fix WHERE run=? AND (n%?=0 OR split=1 OR n=?) ORDER BY n",args)){
                double y=0,x=0;
                while(c.moveToNext()){
                    if(c.isFirst()){y=c.getDouble(0);x=c.getDouble(1);}
                    double dx=Math.IEEEremainder(c.getDouble(1)-x,360);
                    line.put(new JSONArray().put(Math.round(dx*Math.cos(Math.toRadians(y))*1113200))
                        .put(Math.round((c.getDouble(0)-y)*1113200)).put(c.getInt(2)));
                }
            }
        }
        return out.put("history",history).put("line",line).toString();
    }
}
