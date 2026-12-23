//! The floating mini window, styled like macOS Picture-in-Picture.

use std::sync::Arc;

use gpui::{
    AnyElement, App, Bounds, Context, Entity, FocusHandle, IntoElement, MouseButton, MouseMoveEvent, ObjectFit, Render,
    RenderImage, TitlebarOptions, WeakEntity, Window, WindowBackgroundAppearance, WindowBounds, WindowControlArea,
    WindowHandle, WindowKind, WindowOptions, black, div, img, point, prelude::*, px, size, white,
};

use crate::{
    view::{PlayerView, Scrub, format_time, swap_drawn},
    widgets::{BarBounds, Knob, bar, button, fraction_at, icon},
};

const WIDTH: f32 = 440.0;
const RADIUS: f32 = 14.0;

pub struct PipView {
    player: WeakEntity<PlayerView>,
    focus: FocusHandle,
    hovered: bool,
    timeline: BarBounds,
    drawn: Option<Arc<RenderImage>>,
}

/// Opens the mini window in the top right corner of the main window's screen.
pub fn open(
    player: Entity<PlayerView>,
    aspect: f32,
    screen: Option<Bounds<gpui::Pixels>>,
    cx: &mut App,
) -> gpui::Task<gpui::private::anyhow::Result<WindowHandle<PipView>>> {
    let height = (WIDTH / aspect).clamp(180.0, 440.0);
    let size = size(px(WIDTH), px(height));
    let bounds = match screen {
        Some(screen) => Bounds::new(point(screen.right() - px(WIDTH + 24.0), screen.top() + px(48.0)), size),
        None => Bounds::centered(None, size, cx),
    };
    let options = WindowOptions {
        window_bounds: Some(WindowBounds::Windowed(bounds)),
        window_min_size: Some(gpui::size(px(280.), px(160.))),
        kind: WindowKind::PopUp,
        // A hidden title bar keeps the window resizable; the traffic lights go off screen.
        titlebar: Some(TitlebarOptions {
            title: None,
            appears_transparent: true,
            traffic_light_position: Some(point(px(-100.), px(-100.))),
        }),
        window_background: WindowBackgroundAppearance::Transparent,
        focus: false,
        ..Default::default()
    };
    cx.open_window(options, move |window, cx| {
        cx.new(|cx| {
            cx.observe(&player, |_, _, cx| cx.notify()).detach();
            // Closed by the system rather than by our buttons.
            cx.on_release(|this: &mut PipView, cx| {
                let _ = this.player.update(cx, |player, cx| player.pip_closed(cx));
            })
            .detach();
            let focus = cx.focus_handle();
            window.focus(&focus, cx);
            PipView {
                player: player.downgrade(),
                focus,
                hovered: false,
                timeline: BarBounds::default(),
                drawn: None,
            }
        })
    })
}

impl PipView {
    fn update_player(&self, cx: &mut Context<Self>, change: impl FnOnce(&mut PlayerView, &mut Context<PlayerView>)) {
        let _ = self.player.update(cx, change);
    }

    fn controls(&self, paused: bool, time: f64, duration: f64, cx: &mut Context<Self>) -> AnyElement {
        let circle = |id: &'static str, diameter: f32| {
            button(id, diameter)
                .rounded_full()
                .bg(black().opacity(0.45))
                .border_1()
                .border_color(white().opacity(0.18))
                .text_color(white())
        };
        let skip = |id: &'static str, name: &str, seconds: f64, cx: &mut Context<Self>| {
            circle(id, 48.)
                .relative()
                .child(icon(name).size(px(28.)))
                .child(
                    div()
                        .absolute()
                        .inset_0()
                        .flex()
                        .items_center()
                        .justify_center()
                        .pt(px(2.))
                        .text_size(px(9.))
                        .child("10"),
                )
                .on_click(
                    cx.listener(move |this, _, _, cx| this.update_player(cx, |player, cx| player.skip(seconds, cx))),
                )
        };
        let progress = if duration > 0.0 { time / duration } else { 0.0 };
        let timeline = self.timeline.clone();

        div()
            .absolute()
            .inset_0()
            .rounded(px(RADIUS))
            .bg(black().opacity(0.25))
            .child(
                circle("pip-close", 32.)
                    .absolute()
                    .top_3()
                    .left_3()
                    .child(icon("xmark").size(px(13.)))
                    .on_click(
                        cx.listener(|this, _, _, cx| this.update_player(cx, |player, cx| player.close_pip(true, cx))),
                    ),
            )
            .child(
                circle("pip-return", 32.)
                    .absolute()
                    .top_3()
                    .right_3()
                    .child(icon("pip-exit").size(px(18.)))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.update_player(cx, |player, cx| player.close_pip(false, cx));
                        cx.activate(true);
                    })),
            )
            .child(
                div()
                    .absolute()
                    .inset_0()
                    .flex()
                    .items_center()
                    .justify_center()
                    .gap_6()
                    .child(skip("pip-back", "back-10", -10.0, cx))
                    .child(
                        circle("pip-play", 62.)
                            .child(icon(if paused { "play" } else { "pause" }).size(px(28.)))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.update_player(cx, |player, cx| player.toggle_pause(cx))
                            })),
                    )
                    .child(skip("pip-forward", "forward-10", 10.0, cx)),
            )
            .child(
                div()
                    .occlude()
                    .absolute()
                    .bottom_2()
                    .left_2()
                    .right_2()
                    .h(px(34.))
                    .px_3()
                    .flex()
                    .items_center()
                    .gap_2()
                    .rounded_full()
                    .bg(black().opacity(0.55))
                    .border_1()
                    .border_color(white().opacity(0.18))
                    .text_color(white().opacity(0.75))
                    .text_size(px(11.))
                    .child(format_time(time))
                    .child(
                        div()
                            .flex_1()
                            .child(bar("pip-timeline", progress, 8., Knob::None, &timeline, {
                                let this = cx.weak_entity();
                                move |fraction, _, cx| {
                                    let _ = this.update(cx, |this, cx| {
                                        this.update_player(cx, |player, cx| {
                                            player.scrub_to(Scrub::Timeline, fraction, cx)
                                        })
                                    });
                                }
                            })),
                    )
                    .child(format!("-{}", format_time(duration - time))),
            )
            .into_any_element()
    }
}

impl Render for PipView {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let Some(player) = self.player.upgrade() else {
            return div().into_any_element();
        };
        let (frame, paused, time, duration, scrubbing) = {
            let player = player.read(cx);
            player.render_at(window.viewport_size(), window.scale_factor());
            (
                player.frame(),
                player.paused(),
                player.time(),
                player.duration(),
                player.scrubbing(),
            )
        };
        swap_drawn(&mut self.drawn, frame.clone(), window, cx);
        let show_controls = self.hovered || scrubbing;

        div()
            .id("pip")
            .key_context("Player")
            .track_focus(&self.focus)
            .size_full()
            .relative()
            .rounded(px(RADIUS))
            .bg(black())
            .window_control_area(WindowControlArea::Drag)
            .on_hover(cx.listener(|this, hovered: &bool, _, cx| {
                this.hovered = *hovered;
                cx.notify();
            }))
            .on_mouse_down(MouseButton::Left, |_, window, _| window.start_window_move())
            .on_mouse_move(cx.listener(|this, event: &MouseMoveEvent, _, cx| {
                let fraction = fraction_at(&this.timeline, event.position.x);
                let pressed = event.pressed_button == Some(MouseButton::Left);
                this.update_player(cx, |player, cx| player.scrub_moved(fraction, pressed, cx));
            }))
            .on_mouse_up(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| this.update_player(cx, |player, cx| player.scrub_end(cx))),
            )
            .on_mouse_up_out(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| this.update_player(cx, |player, cx| player.scrub_end(cx))),
            )
            .on_action(cx.listener(|this, _: &crate::view::PlayPause, _, cx| {
                this.update_player(cx, |player, cx| player.toggle_pause(cx))
            }))
            .on_action(cx.listener(|this, _: &crate::view::SeekForward, _, cx| {
                this.update_player(cx, |player, cx| player.skip(5.0, cx))
            }))
            .on_action(cx.listener(|this, _: &crate::view::SeekBackward, _, cx| {
                this.update_player(cx, |player, cx| player.skip(-5.0, cx))
            }))
            .on_action(cx.listener(|this, _: &crate::view::Cancel, _, cx| {
                this.update_player(cx, |player, cx| player.close_pip(false, cx))
            }))
            .when_some(frame, |root, frame| {
                root.child(
                    img(frame)
                        .size_full()
                        .rounded(px(RADIUS))
                        .object_fit(ObjectFit::Contain),
                )
            })
            .when(show_controls, |root| {
                root.child(self.controls(paused, time, duration, cx))
            })
            .into_any_element()
    }
}
