// WebView runs this module on a single JS thread. Only numbers leave the parser.
use std::cell::RefCell;
thread_local! {
    static INPUT: RefCell<Vec<u8>> = const { RefCell::new(Vec::new()) };
    static REPORT: RefCell<[f64; 5]> = const { RefCell::new([0.; 5]) };
}

#[no_mangle]
pub extern "C" fn reserve_input(n: usize) -> *mut u8 {
    if n == 0 || n > 8*1024*1024 { return std::ptr::null_mut(); }
    INPUT.with(|b| {
        let mut bytes = b.borrow_mut();
        bytes.resize(n, 0);
        bytes.as_mut_ptr()
    })
}

#[no_mangle]
pub extern "C" fn inspect_gpx() -> *const f64 {
    INPUT.with(|b| {
        let bytes = b.take();
        let Ok(text) = std::str::from_utf8(&bytes) else { return std::ptr::null(); };
        let Ok(data) = crate::analysis::analyze(text, &[], &[]) else { return std::ptr::null(); };
        let points = data.segments.iter().map(Vec::len).sum::<usize>();
        REPORT.with(|out| {
            let mut r = out.borrow_mut();
            *r = [data.distance_m, data.duration_s.unwrap_or(-1.),
                data.pace_min_km.unwrap_or(-1.), points as f64, data.segments.len() as f64];
            r.as_ptr()
        })
    })
}
