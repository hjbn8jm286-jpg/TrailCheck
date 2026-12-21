import SwiftUI
import UniformTypeIdentifiers

@main struct TrailApp:App {
    var body:some Scene{
        WindowGroup {
            Home()
            #if os(macOS)
                .frame(minWidth:420,minHeight:630)
            #endif
        }
    }
}

private let pine=Color(red:0.045,green:0.23,blue:0.22)
private let mint=Color(red:0.56,green:0.95,blue:0.79)
private let accent=Color(red:0.02,green:0.44,blue:0.36)

struct Trace:View {
    let points:[Fix]
    var body:some View{
        Canvas { ctx,size in
            let w=size.width,h=size.height
            for x in stride(from:CGFloat(6),to:w,by:18) {
                for y in stride(from:CGFloat(6),to:h,by:18) {
                    ctx.fill(Path(ellipseIn:CGRect(x:x,y:y,width:1.6,height:1.6)),with:.color(.white.opacity(0.18)))
                }
            }
            guard let o=points.first else{return}
            let cosLat=cos(o.lat * .pi / 180)
            let a=points.map{CGPoint(x:($0.lon-o.lon).remainder(dividingBy:360)*cosLat,y:o.lat-$0.lat)}
            let xs=a.map{$0.x},ys=a.map{$0.y}
            let x0=xs.min()!,x1=xs.max()!,y0=ys.min()!,y1=ys.max()!
            let scale=min((w-24)/max(x1-x0,0.000001),(h-24)/max(y1-y0,0.000001))
            var path=Path(),p=CGPoint.zero
            for (i,v) in a.enumerated(){
                p=CGPoint(x:w/2+(v.x-(x0+x1)/2)*scale,y:h/2+(v.y-(y0+y1)/2)*scale)
                if i==0 || points[i].starts{path.move(to:p)}else{path.addLine(to:p)}
            }
            ctx.stroke(path,with:.color(mint),style:StrokeStyle(lineWidth:3,lineCap:.round,lineJoin:.round))
            ctx.fill(Path(ellipseIn:CGRect(x:p.x-5,y:p.y-5,width:10,height:10)),with:.color(.white))
        }.frame(height:155)
    }
}

struct Panel:View {
    var track:Track
    var title:String
    var body:some View {
        VStack(alignment:.leading,spacing:14){
            Text(title).foregroundStyle(mint).lineLimit(1)
            HStack(alignment:.firstTextBaseline){
                Text(track.km).font(.system(size:46,weight:.semibold,design:.rounded)).minimumScaleFactor(0.6).lineLimit(1)
                Text("公里").font(.callout)
            }
            Trace(points:track.points).overlay{
                if track.points.isEmpty{Label("等待轨迹点",systemImage:"location.circle").foregroundStyle(mint)}
            }
            Divider().overlay(.white.opacity(0.3))
            HStack{
                metric("时长",track.duration);Spacer()
                metric("配速 / 公里",track.pace);Spacer()
                metric("轨迹点",String(track.points.count))
            }
        }.monospacedDigit().foregroundStyle(.white).padding(20).background(pine,in:RoundedRectangle(cornerRadius:23))
    }
    func metric(_ label:String,_ value:String)->some View {
        VStack(alignment:.leading,spacing:5){Text(label).font(.caption).foregroundStyle(mint);Text(value).font(.headline)}
    }
}

struct Home:View{
    @StateObject private var rec=Recorder()
    @State private var tab=0
    @State private var imported:Track?
    @State private var fileName=""
    @State private var picker=false
    @State private var viewed:Track?
    @State private var remove:Track?
    @State private var issue:String?
    var body:some View {
        ScrollView{
            VStack(alignment:.leading,spacing:18){
                HStack{Label("轨迹核对",systemImage:"mountain.2.fill").font(.title2.bold());Spacer()
                    Text(rec.run==nil ? "本机记录":"● 正在定位").font(.caption).foregroundStyle(accent)}
                Picker("功能",selection:$tab){
                    Text("户外记录").tag(0);Text("GPX 分析").tag(1);Text("规则文件").tag(2)
                }.pickerStyle(.segmented)
                if tab==0 { outdoor }
                if tab==1 { analysis }
                if tab==2 { rules }
            }.padding(20).frame(maxWidth:620).frame(maxWidth:.infinity)
        }.tint(accent)
        .fileImporter(isPresented:$picker,allowedContentTypes:[.data]){ result in
            do {
                let url=try result.get()
                let access=url.startAccessingSecurityScopedResource()
                defer{if access{url.stopAccessingSecurityScopedResource()}}
                let handle=try FileHandle(forReadingFrom:url)
                defer{try? handle.close()}
                let parsed=try GPX.read(handle.read(upToCount:8*1024*1024+1) ?? Data())
                imported=parsed;fileName=url.lastPathComponent
            }catch{issue=error.localizedDescription}
        }
        .alert("轨迹核对",isPresented:Binding(get:{issue != nil || rec.error != nil},set:{if !$0{issue=nil;rec.error=nil}})){
            Button("好",role:.cancel){}
        }message:{Text(issue ?? rec.error ?? "")}
        .confirmationDialog("删除本机轨迹？",isPresented:Binding(get:{remove != nil},set:{if !$0 {remove=nil}}),titleVisibility:.visible){
            Button("删除这次记录",role:.destructive){if let t=remove{rec.delete(t);if viewed?.id==t.id{viewed=nil}}}
        }
    }
    @ViewBuilder var outdoor:some View {
        if let run=rec.run {
            TimelineView(.periodic(from:Date(),by:1)){ tick in
                Panel(track:timed(run,tick.date),title:"本次距离")
            }
        }else{
            Panel(track:viewed ?? rec.history.first ?? Track(),title:rec.history.isEmpty ? "本次距离":"已保存轨迹")
        }
        Text(rec.message).font(.subheadline).foregroundStyle(.secondary)
        Button {
            if rec.run==nil {viewed=nil;rec.request()}else{rec.stop()}
        } label:{
            Label(rec.run==nil ? "开始记录":"结束并保存",systemImage:rec.run==nil ? "play.fill":"stop.fill")
                .frame(maxWidth:.infinity).padding(.vertical,8)
        }.buttonStyle(.borderedProminent).controlSize(.large).tint(rec.run==nil ? accent:Color(red:0.6,green:0.27,blue:0.17))
        HStack{
            Text("本机记录").font(.headline);Spacer()
            Text(String(format:"累计 %.3f 公里",rec.history.reduce(0){$0+$1.meters}/1000)).font(.subheadline)
        }
        if rec.history.isEmpty{Text("结束后可在这里回看轨迹。").foregroundStyle(.secondary)}
        ForEach(rec.history){ t in
            HStack{
                Button{viewed=t}label:{
                    VStack(alignment:.leading){Text(t.start.formatted(date:.abbreviated,time:.shortened));Text(t.km+" 公里 · "+t.duration).font(.caption)}
                }.buttonStyle(.plain)
                Spacer()
                Button("删除",role:.destructive){remove=t}
            }.disabled(rec.run != nil)
            Divider()
        }
    }
    func timed(_ t:Track,_ now:Date)->Track{
        var r=t;r.seconds=max(0,now.timeIntervalSince(r.start));return r
    }
    @ViewBuilder var analysis:some View{
        if let t=imported{
            Panel(track:t,title:fileName)
            if t.seconds==nil{Text("时间缺失或顺序异常，仅显示轨迹和距离。")}
        }
        Button("选择 GPX 文件"){picker=true}.buttonStyle(.borderedProminent).controlSize(.large)
        Text("仅分析本地文件，不计入户外记录。支持普通时间和 CDATA，文件上限为 8 MB。").foregroundStyle(.secondary)
    }
    @ViewBuilder var rules:some View{
        Text("运动世界广告域名规则").font(.headline)
        Text("这里提供 62 条第三方规则，供支持 AdGuard 语法的过滤工具导入。没有启用系统 VPN 或跨应用过滤。")
        if let url=Bundle.main.url(forResource:"rules",withExtension:"txt"){
            ShareLink(item:url){Label("分享规则文件",systemImage:"square.and.arrow.up")}.buttonStyle(.borderedProminent)
        }
        Link("查看 GitHub 来源",destination:URL(string:"https://github.com/xyj19/ydsjxy-adblock")!)
    }
}
