use super::analysis::{analyze,Analysis,distance};
fn track(a:&str,b:&str)->Analysis{
 let xml=format!(r#"<gpx xmlns="http://www.topografix.com/GPX/1/1" version="1.1" creator="Local QA"><trk><trkseg><trkpt lat="0" lon="0"><time>{a}</time></trkpt><trkpt lat="0" lon="0.01"><time>{b}</time></trkpt></trkseg></trk></gpx>"#);
 analyze(&xml,&[],&[]).unwrap()
}
const A:&str="2026-01-01T00:00:00Z";
const B:&str="2026-01-01T00:01:00Z";
#[test]fn equator_reference(){
 let t=track(A,B); let ellipsoid=6378137.*0.01f64.to_radians();
 println!("reference WGS84 {:.4} m, result {:.4} m, difference {:.4} percent",ellipsoid,t.distance_m,100.*(t.distance_m/ellipsoid-1.));
 assert!((t.distance_m/ellipsoid-1.).abs()<0.002);
 assert_eq!(t.duration_s,Some(60.));
}
#[test]fn cdata_equivalence(){
 let t=track(A,B);let c=track(&format!("<![CDATA[{A}]]>"),&format!("<![CDATA[{B}]]>"));
 println!("plain {:?} s, CDATA {:?} s, CDATA warnings {:?}",t.duration_s,c.duration_s,c.warnings);
 assert_eq!(c.distance_m,t.distance_m);
 assert_eq!(c.duration_s,t.duration_s);assert_eq!(c.pace_min_km,t.pace_min_km);
}
#[test]fn time_zones(){assert_eq!(track(A,"2026-01-01T08:01:00+08:00").duration_s,Some(60.));}
#[test]fn subsecond(){assert_eq!(track(A,"2026-01-01T00:01:00.500Z").duration_s,Some(60.5));}
#[test]fn invalid_times(){for(a,b)in [(B,A),(A,A),("",B),("bad",B)]{let t=track(a,b);assert!(t.pace_min_km.is_none() && t.duration_s.is_none() && !t.warnings.is_empty());}}
#[test]fn disconnected_segments(){
 let x=r#"<gpx><trk><trkseg><trkpt lat="0" lon="1"/><trkpt lat="0" lon="1.01"/></trkseg><trkseg><trkpt lat="0" lon="120"/><trkpt lat="0" lon="120.01"/></trkseg></trk></gpx>"#;
 let t=analyze(x,&[],&[]).unwrap();assert!((t.distance_m-2223.899).abs()<0.01);
}
#[test]fn dateline(){assert!((distance((0.,179.995),(0.,-179.995))-1111.949).abs()<0.01);}
#[test]fn invalid_coordinates(){for x in ["-91","NaN","inf","98.9"]{let s=format!("<gpx><trk><trkseg><trkpt lat='{x}' lon='0'/><trkpt lat='0' lon='1'/></trkseg></trk></gpx>");assert!(analyze(&s,&[],&[]).is_err());}}
#[test]fn distance_symmetry_10000(){for n in 0..10000 {let a=((n*719%179)-89,(n*457%359)-179);let p=(a.0 as f64,a.1 as f64);let q=(82.25,73.4);let d=distance(p,q);assert!(d.is_finite()&&d>=0.);assert!((d-distance(q,p)).abs()<0.000001);assert_eq!(distance(p,p),0.);}}

#[test]
fn sample_files_give_identical_time_and_pace() {
    let plain = analyze(include_str!("../samples/plain.gpx"), &[], &[]).unwrap();
    let cdata = analyze(include_str!("../samples/cdata.gpx"), &[], &[]).unwrap();
    assert_eq!(plain.duration_s, Some(60.0));
    assert!(plain.pace_min_km.unwrap().is_finite());
    assert_eq!(plain.duration_s, cdata.duration_s);
    assert_eq!(plain.distance_m, cdata.distance_m);
    assert_eq!(plain.pace_min_km, cdata.pace_min_km);
    assert_eq!(plain.warnings, cdata.warnings);
    println!("GPX fixtures: {:?} s, {:.4} m, {:.6} min/km", cdata.duration_s,
             cdata.distance_m, cdata.pace_min_km.unwrap());
}

#[test]
fn timestamps_can_span_xml_fragments() {
    let t = track(
        "  2026-01-<![CDATA[01T00:]]><!--split-->00:00Z  ",
        "<![CDATA[\n2026-01-01]]><![CDATA[T00:01:00Z\n]]>",
    );
    assert_eq!(t.duration_s, Some(60.0));
}

#[test]
fn whitespace_and_invalid_cdata_cannot_supply_a_time() {
    for end in ["<![CDATA[  ]]>", "<![CDATA[invalid]]>", "2026-01-0 <![CDATA[1T00:01:00Z]]>"] {
        let parsed = track(A, end);
        assert!(parsed.duration_s.is_none() && parsed.pace_min_km.is_none());
    }
}

#[test]
fn extension_time_does_not_replace_track_time() {
    let xml = include_str!("../samples/plain.gpx").replace(
        "</trkpt>",
        "<extensions><time><![CDATA[ignored]]></time></extensions></trkpt>",
    );
    assert_eq!(analyze(&xml, &[], &[]).unwrap().duration_s, Some(60.0));
}

#[test]
fn numeric_xml_reference_is_not_dropped() {
    assert_eq!(track(A, "2026-01-01T00:01:00&#x5a;").duration_s, Some(60.0));
}

#[test]
fn nested_markup_is_not_a_timestamp() {
    let xml = include_str!("../samples/plain.gpx").replace("<time>", "<time><x/>");
    assert!(analyze(&xml, &[], &[]).is_err());
}
