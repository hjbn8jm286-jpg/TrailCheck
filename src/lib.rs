#![allow(dead_code)]
extern crate self as route_planner;
mod graph;
pub use graph::{point_in_polygon,Coord};
mod boundary;
mod gpx;
mod geom;
mod analysis;
mod model;
mod stats;
#[cfg(test)] mod local_checks;

#[cfg(target_arch = "wasm32")]
mod viewer;
