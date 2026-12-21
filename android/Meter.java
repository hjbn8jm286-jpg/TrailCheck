package local.gpx.checks;

// Track time is monotonic. A long gap starts a new segment with zero added distance.
final class Meter {
    static final int SKIP=0, FIRST=1, MOVE=2;
    long previous=-1, lastGood=-1;
    double lat,lon,accuracy,metres;
    int points;
    void gap(){lastGood=-1;}
    int sample(long t,double y,double x,double err,double speed) {
        if(!Double.isFinite(y)||!Double.isFinite(x)||Math.abs(y)>90||Math.abs(x)>180||
           !(err>0 && err<=25) || t<0 || t<=previous || t<=lastGood) return SKIP;
        boolean start=lastGood<0 || t-lastGood>30000;
        if(!start){
            double dy=Math.toRadians(y-lat),dx=Math.toRadians(x-lon);
            double h=Math.pow(Math.sin(dy/2),2)+Math.cos(Math.toRadians(lat))*
                Math.cos(Math.toRadians(y))*Math.pow(Math.sin(dx/2),2);
            double d=12742000*Math.asin(Math.sqrt(Math.min(h,1.0)));
            if(d>12*(t-previous)/1000.0 || speed>12) return SKIP;
            lastGood=t;
            if(d<Math.max(3.5,0.7*Math.max(accuracy,err)) || (speed>=0 && speed<0.45)) return SKIP;
            metres+=d;
        } else if(speed>12) return SKIP;
        lastGood=previous=t;
        lat=y; lon=x; accuracy=err;
        points++;
        return start?FIRST:MOVE;
    }
}
