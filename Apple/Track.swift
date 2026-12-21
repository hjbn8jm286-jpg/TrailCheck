import Foundation

struct Fix: Codable {
    let lat, lon: Double
    let time: Date?
    let starts: Bool
    func distance(_ b: Fix) -> Double {
        let r = Double.pi / 180
        let h = pow(sin((b.lat-lat)*r/2),2) + cos(lat*r)*cos(b.lat*r)*pow(sin((b.lon-lon)*r/2),2)
        return 12742000 * asin(sqrt(min(1, max(h,0))))
    }
}

struct Track: Codable, Identifiable {
    var id = UUID()
    var start = Date()
    var points = [Fix]()
    var meters = 0.0
    var seconds: Double? = 0
    var km: String { String(format: "%.3f", meters / 1000) }
    var duration: String { seconds.map(clockText) ?? "—" }
    var pace: String {
        guard let t=seconds,t>0,meters>0.1 else{return "—"}
        return clockText(t*1000/meters)
    }
    mutating func add(_ point: Fix) {
        if let last=points.last,!point.starts {
            meters += last.distance(point)
            if let a=last.time,let b=point.time,b>a,let s=seconds {seconds=s+b.timeIntervalSince(a)}
            else {seconds=nil}
        }
        points.append(point)
    }
}

func clockText(_ seconds: Double) -> String {
    guard seconds.isFinite,seconds>=0,seconds<1e9 else{return "—"}
    let t=Int(seconds.rounded())
    return (t>=3600 ? "\(t/3600):":"") + String(format:"%02d:%02d",t/60%60,t%60)
}

struct Meter {
    var run = Track()
    var lastGood:Date?
    var lastAccuracy = 0.0
    mutating func accept(lat:Double,lon:Double,at time:Date,accuracy:Double,speed:Double) -> Bool {
        guard (-90...90).contains(lat),(-180...180).contains(lon),accuracy>0,accuracy<=25,
              speed<=12,time>=run.start,lastGood.map({time>$0}) ?? true else{return false}
        let first = lastGood.map{time.timeIntervalSince($0)>30} ?? true
        let p=Fix(lat:lat,lon:lon,time:time,starts:first)
        if let prev=run.points.last,let old=prev.time,!first {
            let d=prev.distance(p)
            guard d<=12*time.timeIntervalSince(old) else{return false}
            lastGood=time
            guard d>=max(3.5,0.7*max(accuracy,lastAccuracy)),speed<0 || speed>=0.45 else{return false}
        }
        lastAccuracy=accuracy
        lastGood=time
        run.add(p)
        run.seconds=time.timeIntervalSince(run.start)
        return true
    }
}

enum GPXError: String, LocalizedError {
    case format="请选择有效的 GPX 轨迹文件，至少包含两个轨迹点。"
    case size="请选择不超过 8 MB 的 GPX 文件。"
    case coordinate="轨迹点缺少经纬度，或坐标超出范围。"
    var errorDescription:String?{rawValue}
}

final class GPX: NSObject, XMLParserDelegate {
    private var track=Track()
    private var names=[String]()
    private var split=true
    private var coords:(Double,Double)?
    private var text:String?
    private var date:Date?
    private var problem:GPXError?
    private let iso=ISO8601DateFormatter()
    private let fraction:ISO8601DateFormatter = {
        let f=ISO8601DateFormatter()
        f.formatOptions=[.withInternetDateTime,.withFractionalSeconds]
        return f
    }()
    static func read(_ data: Data) throws -> Track {
        guard data.count<=8*1024*1024 else{throw GPXError.size}
        guard let xml=String(data:data,encoding:.utf8),!xml.contains("<!DOCTYPE") else{throw GPXError.format}
        let p=XMLParser(data:data), delegate=GPX()
        p.shouldProcessNamespaces=true
        p.shouldResolveExternalEntities=false
        p.delegate=delegate
        guard p.parse(),delegate.track.points.count>=2 else{throw delegate.problem ?? GPXError.format}
        if delegate.track.seconds==0{delegate.track.seconds=nil}
        if let start=delegate.track.points.first?.time{delegate.track.start=start}
        return delegate.track
    }
    func parser(_ p:XMLParser,didStartElement name:String,namespaceURI:String?,qualifiedName:String?,attributes a:[String:String]) {
        if (names.isEmpty && name != "gpx") || text != nil || names.count>100 {p.abortParsing();return}
        if name=="trkseg"{split=true}
        if name=="trkpt" {
            guard coords==nil,let y=Double(a["lat"] ?? ""),let x=Double(a["lon"] ?? ""),
                  (-90...90).contains(y),(-180...180).contains(x) else{problem = .coordinate;p.abortParsing();return}
            coords=(y,x);date=nil
        }
        if name=="time" && names.last=="trkpt"{text=""}
        names.append(name)
    }
    func parser(_ parser:XMLParser,foundCharacters string:String){text?.append(string)}
    func parser(_ parser:XMLParser,foundCDATA data:Data){text?.append(String(decoding:data,as:UTF8.self))}
    func parser(_ p:XMLParser,didEndElement name:String,namespaceURI:String?,qualifiedName:String?) {
        if name=="time",let raw=text {
            let t=raw.trimmingCharacters(in:.whitespacesAndNewlines)
            date=iso.date(from:t) ?? fraction.date(from:t)
            text=nil
        }
        if name=="trkpt",let (y,x)=coords {
            track.add(Fix(lat:y,lon:x,time:date,starts:split))
            coords=nil;split=false
        }
        _=names.popLast()
    }
}
