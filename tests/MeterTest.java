package local.gpx.checks;

public class MeterTest {
    static int checks;
    static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
        System.out.println("PASS "+what);
        checks++;
    }
    public static void main(String[] args) {
        Meter m=new Meter();
        check(m.sample(1000,0,0,4,0)==Meter.FIRST && m.metres==0,"first fix is not distance");
        check(m.sample(1100,0,0.00001,4,0)==Meter.SKIP,"tiny drift");
        check(m.sample(1700,0,0.00005,4,0)==Meter.SKIP,"stationary fix");
        check(m.sample(1900,0,0.00010,45,2)==Meter.SKIP,"inaccurate fix");
        check(m.sample(6000,0,0.00010,4,2)==Meter.MOVE,"movement");
        check(Math.abs(m.metres-11.11949)<.001,"reference length");
        check(m.sample(6000,0,0.00020,4,2)==Meter.SKIP,"duplicate time");
        check(m.sample(5300,0,0.00020,4,2)==Meter.SKIP,"backwards time");
        check(m.sample(7000,10,10,4,2)==Meter.SKIP,"jump");
        check(m.sample(9000,91,0,5,1)==Meter.SKIP,"invalid latitude");
        check(m.sample(10000,0,Double.NaN,5,1)==Meter.SKIP,"invalid longitude");
        double before=m.metres;
        check(m.sample(50000,0,1,4,2)==Meter.FIRST && m.metres==before,"no bridge across signal loss");
        m.gap();
        check(m.sample(52000,0,3,5,2)==Meter.FIRST && m.metres==before,"no bridge after GPS disabled");
        check(m.sample(56000,0,3.00010,5,2)==Meter.MOVE && Math.abs(m.metres-2*before)<.001,"sum across segments");
        check(m.points==5,"count accepted fixes");
        System.out.println(checks+" checks passed");
    }
}
