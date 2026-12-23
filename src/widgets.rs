//! Controls drawn to look like Open MPlayer's SwiftUI ones.

use std::{cell::Cell, rc::Rc};

use gpui::{
    App, Bounds, Div, IntoElement, MouseButton, MouseDownEvent, Pixels, Stateful, Window, canvas, div, prelude::*, px,
    relative, rgb, white,
};
use gpui_component::Icon;

pub fn icon(name: &str) -> Icon {
    Icon::default().path(format!("media/{name}.svg"))
}

/// A plain clickable square with no background, like SwiftUI's plain button.
pub fn button(id: &'static str, size: f32) -> Stateful<Div> {
    div()
        .id(id)
        .debug_selector(move || id.into())
        .flex()
        .flex_none()
        .items_center()
        .justify_center()
        .size(px(size))
        .cursor_pointer()
        .active(|style| style.opacity(0.6))
}

#[derive(Clone, Copy, PartialEq)]
pub enum Knob {
    None,
    /// The seek indicator on the timeline.
    Dot,
    /// The macOS slider knob.
    Capsule,
}

/// Where a bar was last drawn, to turn a pointer position into a fraction.
pub type BarBounds = Rc<Cell<Bounds<Pixels>>>;

pub fn fraction_at(bounds: &BarBounds, x: Pixels) -> f64 {
    let bounds = bounds.get();
    let width = f32::from(bounds.size.width);
    if width <= 0.0 {
        return 0.0;
    }
    f64::from((f32::from(x - bounds.left()) / width).clamp(0.0, 1.0))
}

/// A horizontal progress bar that reports where it was pressed. Dragging is
/// handled by the window, so it keeps working outside the bar.
pub fn bar(
    id: &'static str,
    value: f64,
    thickness: f32,
    knob: Knob,
    bounds: &BarBounds,
    on_press: impl Fn(f64, &mut Window, &mut App) + 'static,
) -> impl IntoElement {
    let value = if value.is_finite() {
        value.clamp(0.0, 1.0) as f32
    } else {
        0.0
    };
    let (record, pressed) = (bounds.clone(), bounds.clone());

    let track = div()
        .relative()
        .w_full()
        .h(px(thickness))
        .rounded_full()
        .bg(white().opacity(0.3))
        .child(div().h_full().w(relative(value)).rounded_full().bg(white()));

    div()
        .id(id)
        .debug_selector(move || id.into())
        .relative()
        .w_full()
        .h(px(20.))
        .flex()
        .items_center()
        .cursor_pointer()
        .child(
            canvas(move |area, _, _| record.set(area), |_, _, _, _| {})
                .absolute()
                .size_full(),
        )
        .child(track)
        .when(knob == Knob::Dot, |bar| {
            bar.child(
                div()
                    .absolute()
                    .top(px(4.))
                    .left(relative(value))
                    .ml(px(-6.))
                    .size(px(12.))
                    .rounded_full()
                    .bg(white()),
            )
        })
        .when(knob == Knob::Capsule, |bar| {
            // The knob stays inside the track at both ends.
            bar.child(
                div().absolute().top(px(3.)).left_0().right(px(20.)).h(px(14.)).child(
                    div()
                        .absolute()
                        .left(relative(value))
                        .w(px(20.))
                        .h_full()
                        .rounded_full()
                        .bg(rgb(0xdadada))
                        .shadow_sm(),
                ),
            )
        })
        .on_mouse_down(MouseButton::Left, move |event: &MouseDownEvent, window, cx| {
            cx.stop_propagation();
            on_press(fraction_at(&pressed, event.position.x), window, cx);
        })
}
