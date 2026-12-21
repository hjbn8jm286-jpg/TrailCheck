import Foundation
import CoreLocation
import Combine

final class Recorder:NSObject, ObservableObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var meter = Meter()
    private var waiting=false
    @Published var history=[Track]()
    @Published var run:Track?
    @Published var message="在室外开始记录，移动后自动累计里程。"
    @Published var error:String?
    private var directory:URL {
        FileManager.default.urls(for:.applicationSupportDirectory,in:.userDomainMask)[0].appendingPathComponent("TrailCheck",isDirectory:true)
    }
    override init(){
        super.init()
        manager.delegate=self
        manager.activityType = .fitness
        manager.desiredAccuracy=kCLLocationAccuracyBest
        manager.distanceFilter=kCLDistanceFilterNone
        do{
            var dir=directory
            try FileManager.default.createDirectory(at:dir,withIntermediateDirectories:true)
            var flags=URLResourceValues()
            flags.isExcludedFromBackup=true
            try dir.setResourceValues(flags)
            for file in try FileManager.default.contentsOfDirectory(at:dir,includingPropertiesForKeys:nil) where file.pathExtension=="json" {
                if let data=try? Data(contentsOf:file),let item=try? JSONDecoder().decode(Track.self,from:data){history.append(item)}
            }
            history.sort{$0.start>$1.start}
        }catch{self.error="未能读取本机记录。"}
    }
    func request(){
        guard run==nil else{return}
        waiting=true
        if manager.authorizationStatus == .notDetermined {
            manager.requestWhenInUseAuthorization()
        }else{locationManagerDidChangeAuthorization(manager)}
    }
    func locationManagerDidChangeAuthorization(_ manager:CLLocationManager){
        switch manager.authorizationStatus {
        case .denied,.restricted:
            if run != nil {stop()}
            waiting=false
            message="请在系统隐私设置中允许定位。"
        case .notDetermined: break
        default:
            guard waiting else{return}
            waiting=false
            guard manager.accuracyAuthorization == .fullAccuracy else{
                message="需要精确位置，请在系统定位设置中开启。";return
            }
            #if os(iOS)
            manager.allowsBackgroundLocationUpdates=true
            manager.showsBackgroundLocationIndicator=true
            manager.pausesLocationUpdatesAutomatically=false
            #endif
            meter=Meter()
            run=meter.run
            message="等待定位，请保持在开阔处。"
            manager.startUpdatingLocation()
        }
    }
    func locationManager(_ manager:CLLocationManager,didUpdateLocations locations:[CLLocation]){
        guard run != nil else{return}
        for l in locations {
            #if os(iOS)
            if l.sourceInformation?.isSimulatedBySoftware==true{continue}
            #endif
            guard abs(l.timestamp.timeIntervalSinceNow)<15 else{continue}
            if l.horizontalAccuracy>25 || l.horizontalAccuracy<=0{message="定位精度不足，暂缓累计。";continue}
            message="定位精度约 "+String(Int(l.horizontalAccuracy))+" 米 · 仅保存在本机"
            if meter.accept(lat:l.coordinate.latitude,lon:l.coordinate.longitude,at:l.timestamp,accuracy:l.horizontalAccuracy,speed:l.speed){
                run=meter.run
                if meter.run.points.count%10==1{save(meter.run)}
            }
        }
    }
    func locationManager(_ manager:CLLocationManager,didFailWithError error:Error){
        if run != nil {message="暂时无法定位，请检查系统权限或移到室外。"}
    }
    private func file(_ t:Track)->URL{directory.appendingPathComponent(t.id.uuidString+".json")}
    private func save(_ t:Track){
        do{try JSONEncoder().encode(t).write(to:file(t),options:.atomic)}
        catch{self.error="轨迹写入失败，请检查存储空间。"}
    }
    func stop(){
        waiting=false
        manager.stopUpdatingLocation()
        #if os(iOS)
        manager.allowsBackgroundLocationUpdates=false
        #endif
        guard var r=run else{return}
        run=nil
        if r.points.isEmpty {message="没有有效定位，未保存。";return}
        r.seconds=max(0,-r.start.timeIntervalSinceNow)
        save(r);history.insert(r,at:0)
        message="记录已结束。"
    }
    func delete(_ t:Track){
        do {
            let url=file(t)
            if FileManager.default.fileExists(atPath:url.path){try FileManager.default.removeItem(at:url)}
            history.removeAll{$0.id==t.id}
        }catch{self.error="无法删除这条记录。"}
    }
}
