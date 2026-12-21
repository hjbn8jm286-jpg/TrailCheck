import Foundation
var n=0
func test(_ ok:Bool,_ note:String){precondition(ok,note);n+=1;print("PASS",note)}
func sample(_ name:String)throws->Track{
    try GPX.read(Data(contentsOf:URL(fileURLWithPath:"Samples/"+name+".gpx")))
}
let a=try sample("plain"),b=try sample("cdata"),c=try sample("three-points"),d=try sample("no-time")
test(a.seconds==60 && abs(a.meters-1111.9493)<0.001,"plain")
test(a.seconds==b.seconds && a.meters==b.meters && b.pace==a.pace,"CDATA")
test(c.seconds==90 && c.points.count==3 && c.pace=="06:45","mixed text")
test(d.seconds==nil && d.pace=="—" && d.meters>111,"missing timestamps")
test((try? GPX.read(Data("<gpx><trkpt lat='91' lon='0'/></gpx>".utf8)))==nil,"bad coordinate")
let gap="<gpx><trk><trkseg><trkpt lat='1' lon='0'/></trkseg><trkseg><trkpt lat='2' lon='0'/></trkseg></trk></gpx>"
test(try GPX.read(Data(gap.utf8)).meters==0,"segment boundary")
var m=Meter()
let t=m.run.start
func take(_ sec:Double,_ x:Double,_ err:Double=4,_ v:Double=2)->Bool{
    m.accept(lat:0,lon:x,at:t.addingTimeInterval(sec),accuracy:err,speed:v)
}
test(take(1,0) && m.run.meters==0,"first point")
test(!take(2,0.00001),"drift")
test(!take(3,0.00005,4,0),"stationary")
test(!take(4,0.0001,40),"poor accuracy")
test(take(7,0.0001) && abs(m.run.meters-11.11949)<0.001,"movement")
test(!take(7,0.0002) && !take(2,0.0002),"stale fixes")
test(!take(8,1),"jump")
let before=m.run.meters
test(take(45,1) && m.run.meters==before,"loss of signal")
test(take(50,1.0001) && abs(m.run.meters-2*before)<0.001,"resume")
let saved=try JSONDecoder().decode(Track.self,from:JSONEncoder().encode(m.run))
test(saved.points.count==4 && saved.meters==m.run.meters,"save and reload")
print(n,"checks passed")
