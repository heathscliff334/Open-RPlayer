//! The player window, matching the Open MPlayer layout.

use std::{
    sync::Arc,
    time::{Duration, Instant},
};

use gpui::{
    AnyElement, Context, Entity, ExternalPaths, FocusHandle, FontWeight, IntoElement, MouseButton, MouseDownEvent,
    MouseMoveEvent, ObjectFit, PathPromptOptions, Pixels, Point, PromptLevel, Render, RenderImage, SharedString, Size,
    Subscription, Window, WindowHandle, actions, black, div, img, linear_color_stop, linear_gradient, prelude::*, px,
    rgb, white,
};
use gpui_component::{
    Icon,
    button::{Button, ButtonVariants},
    input::{Input, InputEvent, InputState},
};

use crate::{
    history::History,
    pip::{self, PipView},
    player::{Player, PlayerEvent},
    source::Source,
    update,
    widgets::{BarBounds, Knob, bar, button, fraction_at, icon},
};

actions!(
    rplayer,
    [
        PlayPause,
        SeekForward,
        SeekBackward,
        VolumeUp,
        VolumeDown,
        SpeedUp,
        SpeedDown,
        NormalSpeed,
        ToggleFullscreen,
        TogglePip,
        Cancel,
        OpenFile,
        OpenUrl,
        DefaultPlayerHelp,
        ShowHelp,
        About,
        CheckForUpdates,
        CloseWindow,
        Minimize,
        Zoom,
        Hide,
        HideOthers,
        ShowAll,
        Quit
    ]
);

const SPEEDS: [f64; 8] = [0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0];
const HIDE_AFTER: Duration = Duration::from_secs(3);
const DRAG_THRESHOLD: f32 = 20.0;
const MONOSPACE: &str = if cfg!(target_os = "windows") {
    "Consolas"
} else {
    "Menlo"
};

/// The bar being dragged.
#[derive(Clone, Copy, PartialEq)]
pub enum Scrub {
    Timeline,
    Volume,
}

#[derive(Clone, Copy)]
enum Gesture {
    Seek(f64),
    Volume(f64),
}

pub struct PlayerView {
    player: Result<Player, String>,
    history: History,
    focus: FocusHandle,

    media: Option<Source>,
    loading: bool,
    error: Option<String>,
    time: f64,
    duration: f64,
    paused: bool,
    volume: f64,
    speed: f64,
    video_size: Option<(u32, u32)>,

    frame: Option<Arc<RenderImage>>,
    /// The frame GPUI last drew, and so the only one holding GPU memory.
    drawn: Option<Arc<RenderImage>>,

    timeline: BarBounds,
    volume_bar: BarBounds,
    scrub: Option<Scrub>,
    pip_active: bool,
    pip_window: Option<WindowHandle<PipView>>,
    controls_visible: bool,
    pointer_on_controls: bool,
    speed_menu: bool,
    last_activity: Instant,
    last_saved: Instant,

    press: Option<Point<Pixels>>,
    gesture: Option<Gesture>,
    feedback: Option<(SharedString, Instant)>,
    url_input: Option<(Entity<InputState>, Subscription)>,
    checking_for_updates: bool,
    downloading_update: bool,
    _subscriptions: Vec<Subscription>,
}

impl PlayerView {
    pub fn new(window: &mut Window, cx: &mut Context<Self>) -> Self {
        let (player, frames) = match Player::new() {
            Ok((player, frames)) => (Ok(player), Some(frames)),
            Err(error) => (Err(error), None),
        };

        let subscriptions = vec![cx.on_app_quit(|this, _| {
            this.save_position();
            async {}
        })];
        // The window was closed: keep the position and take the mini window with it.
        cx.on_release(|this, cx| {
            this.save_position();
            if let Some(window) = this.pip_window.take() {
                cx.defer(move |cx| {
                    let _ = window.update(cx, |_, window, _| window.remove_window());
                });
            }
        })
        .detach();

        // Tests decode nothing, and GPUI's test scheduler rejects wakes from the render thread.
        if let Some(frames) = frames.filter(|_| !cfg!(test)) {
            cx.spawn(async move |this, cx| {
                while let Ok(image) = frames.recv().await {
                    let shown = this.update(cx, |this, cx| {
                        // Frames still in flight from a previous file are dropped.
                        if this.video_size.is_some() {
                            this.frame = Some(image);
                            cx.notify();
                        }
                    });
                    if shown.is_err() {
                        break;
                    }
                }
            })
            .detach();
        }

        cx.spawn_in(window, async move |this, cx| {
            loop {
                cx.background_executor().timer(Duration::from_millis(100)).await;
                if this.update(cx, |this, cx| this.tick(cx)).is_err() {
                    break;
                }
            }
        })
        .detach();

        let focus = cx.focus_handle();
        window.focus(&focus, cx);
        let error = player.as_ref().err().cloned();

        Self {
            player,
            history: History::load(History::default_file()),
            focus,
            media: None,
            loading: false,
            error,
            time: 0.0,
            duration: 0.0,
            paused: false,
            volume: 1.0,
            speed: 1.0,
            video_size: None,
            frame: None,
            drawn: None,
            timeline: BarBounds::default(),
            volume_bar: BarBounds::default(),
            scrub: None,
            pip_active: false,
            pip_window: None,
            controls_visible: true,
            pointer_on_controls: false,
            speed_menu: false,
            last_activity: Instant::now(),
            last_saved: Instant::now(),
            press: None,
            gesture: None,
            feedback: None,
            url_input: None,
            checking_for_updates: false,
            downloading_update: false,
            _subscriptions: subscriptions,
        }
    }

    // Playback

    pub fn open_text(&mut self, text: &str, cx: &mut Context<Self>) {
        match Source::parse(text) {
            Some(source) => self.open(source, cx),
            None => {
                self.error = Some(format!(
                    "Cannot open: {text}\nOnly files and HTTP/HTTPS URLs are supported."
                ));
                cx.notify();
            }
        }
    }

    fn open(&mut self, source: Source, cx: &mut Context<Self>) {
        let Ok(player) = &self.player else { return };
        let target = match &source {
            Source::File(path) if !path.is_file() => {
                self.error = Some(format!("File not found: {}", source.name()));
                cx.notify();
                return;
            }
            Source::File(path) => path.to_string_lossy().into_owned(),
            Source::Web(url) => url.clone(),
        };
        let result = {
            if let (Some(Source::File(path)), false) = (&self.media, self.loading) {
                self.history.save(path, self.time, self.duration);
            }
            player.set_render_size(0, 0);
            player.load(&target)
        };
        self.frame = None;
        self.video_size = None;
        (self.time, self.duration, self.paused) = (0.0, 0.0, false);
        self.loading = result.is_ok();
        self.error = result
            .err()
            .map(|error| format!("Failed to open {}: {error}", source.name()));
        self.media = Some(source);
        self.wake_controls(cx);
    }

    fn has_media(&self) -> bool {
        self.media.is_some()
    }

    fn save_position(&mut self) {
        if let (Some(Source::File(path)), false) = (&self.media, self.loading) {
            self.history.save(path, self.time, self.duration);
            self.last_saved = Instant::now();
        }
    }

    fn set_paused(&mut self, paused: bool, cx: &mut Context<Self>) {
        let Ok(player) = &self.player else { return };
        if !self.has_media() {
            return;
        }
        player.set_paused(paused);
        self.paused = paused;
        if paused {
            self.save_position();
        }
        self.wake_controls(cx);
    }

    fn seek_to(&mut self, seconds: f64, cx: &mut Context<Self>) {
        let Ok(player) = &self.player else { return };
        if self.duration <= 0.0 {
            return;
        }
        self.time = seconds.clamp(0.0, self.duration);
        player.seek(self.time);
        self.wake_controls(cx);
    }

    fn apply_volume(&mut self, volume: f64, cx: &mut Context<Self>) {
        self.volume = volume.clamp(0.0, 1.0);
        if let Ok(player) = &self.player {
            player.set_volume(self.volume);
        }
        cx.notify();
    }

    // Updates

    /// Looks for a newer release and, if the user agrees, installs it and quits.
    pub fn check_for_updates(&mut self, asked: bool, window: &mut Window, cx: &mut Context<Self>) {
        if self.checking_for_updates {
            return;
        }
        let installed = match update::installed_at() {
            Ok(installed) => installed,
            Err(reason) => {
                if asked {
                    drop(window.prompt(PromptLevel::Info, "Updates", Some(&reason), &["OK"], cx));
                }
                return;
            }
        };
        self.checking_for_updates = true;
        cx.spawn_in(window, async move |this, cx| {
            let latest = cx.background_spawn(async { update::latest() }).await;
            let message = match latest {
                Ok(Some(version)) => {
                    let title = format!("Open RPlayer {version} is available");
                    let detail = format!("You have {}. Update now? The app will restart.", update::CURRENT);
                    let answer = cx.prompt(PromptLevel::Info, &title, Some(&detail), &["Update", "Later"]);
                    if answer.await != Ok(0) {
                        None
                    } else {
                        let _ = this.update(cx, |this, cx| {
                            this.save_position();
                            this.downloading_update = true;
                            cx.notify();
                        });
                        let install = cx.background_spawn(async move { update::install(&version, &installed) });
                        match install.await {
                            Ok(()) => {
                                let app: &mut gpui::AsyncApp = cx;
                                app.update(|cx| cx.quit());
                                return;
                            }
                            Err(error) => Some(("Update failed", error)),
                        }
                    }
                }
                Ok(None) if asked => Some((
                    "You're up to date",
                    format!("Open RPlayer {} is the newest version.", update::CURRENT),
                )),
                Err(error) if asked => Some(("Could not check for updates", error)),
                _ => None,
            };
            let _ = this.update_in(cx, |this, window, cx| {
                this.checking_for_updates = false;
                this.downloading_update = false;
                if let Some((title, detail)) = message {
                    drop(window.prompt(PromptLevel::Info, title, Some(&detail), &["OK"], cx));
                }
                cx.notify();
            });
        })
        .detach();
    }

    // Shared with the mini window

    pub fn paused(&self) -> bool {
        self.paused
    }

    pub fn time(&self) -> f64 {
        self.time
    }

    pub fn duration(&self) -> f64 {
        self.duration
    }

    pub fn frame(&self) -> Option<Arc<RenderImage>> {
        self.frame.clone()
    }

    pub fn scrubbing(&self) -> bool {
        self.scrub == Some(Scrub::Timeline)
    }

    /// Renders frames at the size they are shown, never above the video's own size.
    pub fn render_at(&self, viewport: Size<Pixels>, scale: f32) {
        if let Ok(player) = &self.player {
            let screen = (f32::from(viewport.width) * scale, f32::from(viewport.height) * scale);
            let (width, height) = self.video_size.map_or((0, 0), |video| fit(video, screen));
            player.set_render_size(width, height);
        }
    }

    pub fn toggle_pause(&mut self, cx: &mut Context<Self>) {
        self.set_paused(!self.paused, cx);
    }

    pub fn skip(&mut self, seconds: f64, cx: &mut Context<Self>) {
        self.seek_to(self.time + seconds, cx);
    }

    pub fn scrub_to(&mut self, scrub: Scrub, fraction: f64, cx: &mut Context<Self>) {
        self.scrub = Some(scrub);
        match scrub {
            Scrub::Timeline => self.time = fraction * self.duration,
            Scrub::Volume => self.apply_volume(fraction, cx),
        }
        self.wake_controls(cx);
    }

    /// `fraction` is measured along whichever bar is being dragged.
    pub fn scrub_moved(&mut self, fraction: f64, pressed: bool, cx: &mut Context<Self>) {
        match self.scrub {
            Some(scrub) if pressed => self.scrub_to(scrub, fraction, cx),
            Some(_) => self.scrub_end(cx),
            None => {}
        }
    }

    pub fn scrub_end(&mut self, cx: &mut Context<Self>) {
        if self.scrub.take() == Some(Scrub::Timeline) {
            self.seek_to(self.time, cx);
        }
        cx.notify();
    }

    // Mini window

    fn toggle_pip(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        if self.pip_active {
            self.close_pip(false, cx);
            return;
        }
        let Some((width, height)) = self.video_size else { return };
        self.pip_active = true;
        let screen = window.display(cx).map(|display| display.bounds());
        let player = cx.entity();
        // Opening draws the new window, which reads this view, so wait until it is free.
        cx.defer(move |cx| {
            let opening = pip::open(player.clone(), width as f32 / height as f32, screen, cx);
            cx.spawn(async move |cx| {
                let opened = opening.await;
                player.update(cx, |this, cx| {
                    match opened {
                        Ok(window) if this.pip_active && this.pip_window.is_none() => this.pip_window = Some(window),
                        Ok(window) => {
                            let _ = window.update(cx, |_, window, _| window.remove_window());
                        }
                        Err(error) => {
                            eprintln!("could not open the mini window: {error}");
                            this.pip_active = false;
                        }
                    }
                    cx.notify();
                });
            })
            .detach();
        });
        cx.notify();
    }

    /// Returns the video to the main window, pausing it if the mini window was dismissed.
    pub fn close_pip(&mut self, pause: bool, cx: &mut Context<Self>) {
        if pause {
            self.set_paused(true, cx);
        }
        if let Some(window) = self.pip_window.take() {
            cx.defer(move |cx| {
                let _ = window.update(cx, |_, window, _| window.remove_window());
            });
        }
        self.pip_closed(cx);
    }

    pub fn pip_closed(&mut self, cx: &mut Context<Self>) {
        self.pip_active = false;
        self.pip_window = None;
        self.scrub = None;
        cx.notify();
    }

    fn set_speed(&mut self, speed: f64, cx: &mut Context<Self>) {
        self.speed = speed.clamp(0.25, 2.0);
        if let Ok(player) = &self.player {
            player.set_speed(self.speed);
        }
        self.speed_menu = false;
        self.wake_controls(cx);
    }

    fn set_volume(&mut self, volume: f64, cx: &mut Context<Self>) {
        self.apply_volume(volume, cx);
        self.wake_controls(cx);
    }

    fn tick(&mut self, cx: &mut Context<Self>) {
        let Ok(player) = &self.player else { return };

        let events = player.poll_events();
        for event in events {
            match event {
                PlayerEvent::Loaded => {
                    self.loading = false;
                    if let Some(Source::File(path)) = &self.media
                        && let Some(position) = self.history.position(path)
                    {
                        player.seek(position);
                    }
                    cx.notify();
                }
                PlayerEvent::Failed(error) => {
                    let name = self.media.as_ref().map(Source::name).unwrap_or_default();
                    self.error = Some(format!("Failed to play {name}: {error}"));
                    self.media = None;
                    self.loading = false;
                    cx.notify();
                }
            }
        }

        if self.has_media() && !self.loading {
            if player.ended() {
                // Like Open MPlayer: rewind and wait for the user.
                player.set_paused(true);
                player.seek(0.0);
                if let Some(Source::File(path)) = &self.media {
                    self.history.save(path, self.duration, self.duration);
                }
                self.controls_visible = true;
            }

            let video_size = player.video_size();
            let duration = player.duration();
            let paused = player.paused();
            let time = if self.scrub == Some(Scrub::Timeline) {
                self.time
            } else {
                player.time()
            };
            if (video_size, duration, paused, time) != (self.video_size, self.duration, self.paused, self.time) {
                (self.video_size, self.duration, self.paused, self.time) = (video_size, duration, paused, time);
                cx.notify();
            }
            if !paused && self.last_saved.elapsed() >= Duration::from_secs(5) {
                self.save_position();
            }
        }

        if self.pip_active && (self.media.is_none() || self.error.is_some()) {
            self.close_pip(false, cx);
        }

        let idle = self.last_activity.elapsed() >= HIDE_AFTER;
        if self.controls_visible
            && idle
            && !self.paused
            && !self.pointer_on_controls
            && !self.speed_menu
            && self.scrub.is_none()
        {
            self.controls_visible = false;
            cx.notify();
        }
        if self.gesture.is_none()
            && self
                .feedback
                .as_ref()
                .is_some_and(|(_, at)| at.elapsed() > Duration::from_millis(500))
        {
            self.feedback = None;
            cx.notify();
        }
    }

    // Interface

    fn wake_controls(&mut self, cx: &mut Context<Self>) {
        self.controls_visible = true;
        self.last_activity = Instant::now();
        cx.notify();
    }

    pub fn open_file(&mut self, cx: &mut Context<Self>) {
        let paths = cx.prompt_for_paths(PathPromptOptions {
            files: true,
            directories: false,
            multiple: false,
            prompt: None,
        });
        cx.spawn(async move |this, cx| {
            if let Ok(Ok(Some(paths))) = paths.await
                && let Some(path) = paths.into_iter().next()
            {
                let _ = this.update(cx, |this, cx| this.open(Source::File(path), cx));
            }
        })
        .detach();
    }

    pub fn show_url_input(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let input = cx.new(|cx| InputState::new(window, cx).placeholder("https://example.com/video.mp4"));
        let subscription = cx.subscribe_in(&input, window, |this, _, event, window, cx| {
            if matches!(event, InputEvent::PressEnter { .. }) {
                this.submit_url(window, cx);
            }
        });
        input.update(cx, |input, cx| input.focus(window, cx));
        self.url_input = Some((input, subscription));
        cx.notify();
    }

    fn close_url_input(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.url_input = None;
        window.focus(&self.focus, cx);
        cx.notify();
    }

    fn submit_url(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let Some((input, _)) = &self.url_input else { return };
        let text = input.read(cx).value().to_string();
        self.close_url_input(window, cx);
        match Source::parse(&text) {
            Some(source @ Source::Web(_)) => self.open(source, cx),
            _ => self.error = Some("Enter an HTTP or HTTPS URL.".into()),
        }
    }

    fn drag(&mut self, event: &MouseMoveEvent, cx: &mut Context<Self>) {
        let Some(start) = self.press else {
            self.wake_controls(cx);
            return;
        };
        if event.pressed_button != Some(MouseButton::Left) {
            self.press = None;
            self.gesture = None;
            return;
        }
        let dx = f32::from(event.position.x - start.x);
        let dy = f32::from(event.position.y - start.y);
        if self.gesture.is_none() && dx.hypot(dy) < DRAG_THRESHOLD {
            return;
        }
        let gesture = match self.gesture {
            Some(Gesture::Seek(_)) => Gesture::Seek(f64::from(dx) / 10.0),
            Some(Gesture::Volume(_)) => Gesture::Volume(f64::from(-dy) / 200.0),
            None if dx.abs() > dy.abs() => Gesture::Seek(f64::from(dx) / 10.0),
            None => Gesture::Volume(f64::from(-dy) / 200.0),
        };
        let label = match gesture {
            Gesture::Seek(seconds) => format!("{:+}s", seconds as i64),
            Gesture::Volume(delta) => format!("Volume: {}%", ((self.volume + delta).clamp(0.0, 1.0) * 100.0).round()),
        };
        self.gesture = Some(gesture);
        self.feedback = Some((label.into(), Instant::now()));
        cx.notify();
    }

    /// Ends a press on the video: apply the drag, or treat it as a click.
    fn release(&mut self, clicks: usize, window: &mut Window, cx: &mut Context<Self>) {
        if self.press.take().is_none() {
            return;
        }
        match self.gesture.take() {
            Some(Gesture::Seek(seconds)) => self.seek_to(self.time + seconds, cx),
            Some(Gesture::Volume(delta)) => self.set_volume(self.volume + delta, cx),
            None if clicks == 2 => window.toggle_fullscreen(),
            None => {
                self.controls_visible = !self.controls_visible;
                self.speed_menu = false;
                self.last_activity = Instant::now();
                cx.notify();
            }
        }
        if let Some((_, at)) = &mut self.feedback {
            *at = Instant::now();
        }
    }

    fn controls(&self, cx: &mut Context<Self>) -> AnyElement {
        let speaker = match self.volume {
            0.0 => "speaker-mute",
            v if v < 0.33 => "speaker-1",
            v if v < 0.66 => "speaker-2",
            _ => "speaker-3",
        };
        let progress = if self.duration > 0.0 {
            self.time / self.duration
        } else {
            0.0
        };
        let knob = if self.scrub == Some(Scrub::Timeline) {
            Knob::Dot
        } else {
            Knob::None
        };
        // SwiftUI's three stop gradient: clear, 70% black, 90% black.
        let shade = |from: f32, to: f32| {
            linear_gradient(
                180.0,
                linear_color_stop(black().opacity(from), 0.0),
                linear_color_stop(black().opacity(to), 1.0),
            )
        };

        div()
            .id("controls")
            .debug_selector(|| "controls".into())
            .occlude()
            .absolute()
            .bottom_0()
            .left_0()
            .right_0()
            .on_hover(cx.listener(|this, hovered: &bool, _, cx| {
                this.pointer_on_controls = *hovered;
                this.wake_controls(cx);
            }))
            .child(
                div()
                    .absolute()
                    .inset_0()
                    .flex()
                    .flex_col()
                    .child(div().flex_1().bg(shade(0.0, 0.7)))
                    .child(div().flex_1().bg(shade(0.7, 0.9))),
            )
            .child(
                div()
                    .relative()
                    .flex()
                    .flex_col()
                    .gap_3()
                    .py_3()
                    .px_4()
                    .text_color(white())
                    .text_size(px(13.))
                    .font_family(MONOSPACE)
                    .child(bar("timeline", progress, 4., knob, &self.timeline, {
                        let this = cx.weak_entity();
                        move |fraction, _, cx| {
                            let _ = this.update(cx, |this, cx| this.scrub_to(Scrub::Timeline, fraction, cx));
                        }
                    }))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap_6()
                            .child(
                                button("play", 44.)
                                    .child(icon(if self.paused { "play" } else { "pause" }).size(px(22.)))
                                    .on_click(cx.listener(|this, _, _, cx| this.toggle_pause(cx))),
                            )
                            .child(format_time(self.time))
                            .child(div().flex_1())
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap_2()
                                    .child(icon(speaker).size(px(18.)))
                                    .child(div().w(px(100.)).child(bar(
                                        "volume",
                                        self.volume,
                                        4.,
                                        Knob::Capsule,
                                        &self.volume_bar,
                                        {
                                            let this = cx.weak_entity();
                                            move |fraction, _, cx| {
                                                let _ = this
                                                    .update(cx, |this, cx| this.scrub_to(Scrub::Volume, fraction, cx));
                                            }
                                        },
                                    ))),
                            )
                            .child(div().text_color(white().opacity(0.7)).child(format_time(self.duration)))
                            .child(
                                button("speed", 44.)
                                    .w(px(60.))
                                    .gap_1()
                                    .child(format!("{:.2}x", self.speed))
                                    .child(icon("chevron-down").size(px(9.)))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.speed_menu = !this.speed_menu;
                                        this.wake_controls(cx);
                                    })),
                            )
                            .child(
                                button("pip-toggle", 44.)
                                    .child(icon(if self.pip_active { "pip-exit" } else { "pip-enter" }).size(px(20.)))
                                    .on_click(cx.listener(|this, _, window, cx| this.toggle_pip(window, cx))),
                            )
                            .child(
                                button("fullscreen", 44.)
                                    .child(icon("fullscreen").size(px(17.)))
                                    .on_click(|_, window, _| window.toggle_fullscreen()),
                            ),
                    ),
            )
            .into_any_element()
    }

    /// Laid out like the menu macOS shows for a SwiftUI `Menu`.
    fn speed_menu(&self, cx: &mut Context<Self>) -> AnyElement {
        div()
            .occlude()
            .absolute()
            .bottom(px(60.))
            .right(px(76.))
            .w(px(96.))
            .flex()
            .flex_col()
            .p_1()
            .rounded_lg()
            .border_1()
            .border_color(white().opacity(0.15))
            .bg(rgb(0x2a2a2a))
            .shadow_lg()
            .text_color(white())
            .text_size(px(13.))
            .children(SPEEDS.iter().enumerate().map(|(index, &speed)| {
                let mark = if (speed - self.speed).abs() < 0.01 { "✓" } else { "" };
                div()
                    .id(("speed-option", index))
                    .debug_selector(move || format!("speed-{speed:.2}"))
                    .flex()
                    .gap_1()
                    .px_1()
                    .py(px(2.))
                    .rounded_sm()
                    .cursor_pointer()
                    .hover(|style| style.bg(rgb(0x0a60ff)))
                    .child(div().w(px(12.)).child(mark))
                    .child(format!("{speed:.2}x"))
                    .on_click(cx.listener(move |this, _, _, cx| this.set_speed(speed, cx)))
            }))
            .into_any_element()
    }

    fn url_dialog(&self, input: &Entity<InputState>, cx: &mut Context<Self>) -> impl IntoElement + use<> {
        div()
            .occlude()
            .absolute()
            .inset_0()
            .flex()
            .items_center()
            .justify_center()
            .bg(black().opacity(0.6))
            .child(
                div()
                    .w(px(420.))
                    .flex()
                    .flex_col()
                    .gap_3()
                    .p_4()
                    .rounded_lg()
                    .bg(rgb(0x262626))
                    .text_color(white())
                    .child(div().font_weight(FontWeight::SEMIBOLD).child("Open URL"))
                    .child(Input::new(input))
                    .child(
                        div()
                            .flex()
                            .justify_end()
                            .gap_2()
                            .child(
                                Button::new("url-cancel")
                                    .label("Cancel")
                                    .on_click(cx.listener(|this, _, window, cx| this.close_url_input(window, cx))),
                            )
                            .child(
                                Button::new("url-open")
                                    .primary()
                                    .label("Open")
                                    .on_click(cx.listener(|this, _, window, cx| this.submit_url(window, cx))),
                            ),
                    ),
            )
    }
}

impl Render for PlayerView {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        // While the mini window is open it draws the video and sets the render size.
        let shown = if self.pip_active { None } else { self.frame.clone() };
        swap_drawn(&mut self.drawn, shown.clone(), window, cx);
        if !self.pip_active {
            self.render_at(window.viewport_size(), window.scale_factor());
        }

        let surface = div()
            .absolute()
            .inset_0()
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap_4()
            .text_color(rgb(0x8a8a8a))
            .map(|surface| match (&self.media, shown) {
                (None, _) => surface
                    .child(Icon::default().path("icons/film.svg").size(px(72.)))
                    .child(div().text_xl().child("Drop a video file here"))
                    .child(if cfg!(target_os = "macos") {
                        "or press Cmd+O to open"
                    } else {
                        "or press Ctrl+O to open"
                    }),
                (Some(_), _) if self.pip_active => surface.child(icon("pip-enter").size(px(180.))).child(
                    div()
                        .text_size(px(13.))
                        .child("This video is playing in picture in picture."),
                ),
                (Some(_), Some(frame)) => surface.child(img(frame).size_full().object_fit(ObjectFit::Contain)),
                (Some(media), None) if !self.loading => surface.child(media.name()),
                (Some(_), None) => surface,
            })
            .when(self.has_media(), |surface| {
                surface
                    .on_mouse_down(
                        MouseButton::Left,
                        cx.listener(|this, event: &MouseDownEvent, window, cx| {
                            window.focus(&this.focus, cx);
                            this.press = Some(event.position);
                        }),
                    )
                    .on_mouse_up(
                        MouseButton::Left,
                        cx.listener(|this, event: &gpui::MouseUpEvent, window, cx| {
                            this.release(event.click_count, window, cx)
                        }),
                    )
                    .on_mouse_up_out(
                        MouseButton::Left,
                        cx.listener(|this, event: &gpui::MouseUpEvent, window, cx| {
                            this.release(event.click_count, window, cx)
                        }),
                    )
            });

        div()
            .id("player")
            .key_context("Player")
            .track_focus(&self.focus)
            .size_full()
            .relative()
            .bg(black())
            .on_mouse_move(cx.listener(|this, event: &MouseMoveEvent, _, cx| {
                if let Some(scrub) = this.scrub {
                    let bounds = match scrub {
                        Scrub::Timeline => &this.timeline,
                        Scrub::Volume => &this.volume_bar,
                    };
                    let fraction = fraction_at(bounds, event.position.x);
                    this.scrub_moved(fraction, event.pressed_button == Some(MouseButton::Left), cx);
                } else {
                    this.drag(event, cx);
                }
            }))
            .on_mouse_up(MouseButton::Left, cx.listener(|this, _, _, cx| this.scrub_end(cx)))
            .on_mouse_up_out(MouseButton::Left, cx.listener(|this, _, _, cx| this.scrub_end(cx)))
            .on_drop(cx.listener(|this, paths: &ExternalPaths, _, cx| {
                if let Some(path) = paths.paths().first() {
                    this.open(Source::File(path.clone()), cx);
                }
            }))
            .on_action(cx.listener(|this, _: &PlayPause, _, cx| this.set_paused(!this.paused, cx)))
            .on_action(cx.listener(|this, _: &SeekForward, _, cx| this.seek_to(this.time + 5.0, cx)))
            .on_action(cx.listener(|this, _: &SeekBackward, _, cx| this.seek_to(this.time - 5.0, cx)))
            .on_action(cx.listener(|this, _: &VolumeUp, _, cx| this.set_volume(this.volume + 0.1, cx)))
            .on_action(cx.listener(|this, _: &VolumeDown, _, cx| this.set_volume(this.volume - 0.1, cx)))
            .on_action(cx.listener(|this, _: &SpeedUp, _, cx| this.set_speed(this.speed + 0.25, cx)))
            .on_action(cx.listener(|this, _: &SpeedDown, _, cx| this.set_speed(this.speed - 0.25, cx)))
            .on_action(cx.listener(|this, _: &NormalSpeed, _, cx| this.set_speed(1.0, cx)))
            .on_action(|_: &ToggleFullscreen, window, _| window.toggle_fullscreen())
            .on_action(cx.listener(|this, _: &TogglePip, window, cx| this.toggle_pip(window, cx)))
            .on_action(|_: &CloseWindow, window, _| window.remove_window())
            .on_action(|_: &Minimize, window, _| window.minimize_window())
            .on_action(|_: &Zoom, window, _| window.zoom_window())
            .on_action(|_: &About, window, cx| {
                let detail = format!("Version {}\nA Rust player built on GPUI and libmpv.", env!("CARGO_PKG_VERSION"));
                drop(window.prompt(PromptLevel::Info, "Open RPlayer", Some(&detail), &["OK"], cx));
            })
            .on_action(|_: &ShowHelp, window, cx| {
                let keys = "Space: play or pause\nLeft/Right: seek 5 seconds\nUp/Down: volume\n\
                            [ ] \\: speed\nF: full screen\nEsc: close or leave full screen";
                drop(window.prompt(PromptLevel::Info, "Keyboard shortcuts", Some(keys), &["OK"], cx));
            })
            .on_action(cx.listener(|this, _: &Cancel, window, cx| {
                if this.url_input.is_some() {
                    this.close_url_input(window, cx);
                } else if this.error.take().is_some() {
                    cx.notify();
                } else if this.speed_menu {
                    this.speed_menu = false;
                    cx.notify();
                } else if window.is_fullscreen() {
                    window.toggle_fullscreen();
                }
            }))
            .on_action(cx.listener(|this, _: &OpenFile, _, cx| this.open_file(cx)))
            .on_action(cx.listener(|this, _: &OpenUrl, window, cx| this.show_url_input(window, cx)))
            .on_action(|_: &DefaultPlayerHelp, window, cx| {
                let steps = if cfg!(target_os = "macos") {
                    "Right-click a video file, choose Get Info, pick Open RPlayer under \"Open with\", then click \"Change All\"."
                } else {
                    "Right-click a video file, choose \"Open with\", pick Open RPlayer and select \"Always\"."
                };
                drop(window.prompt(PromptLevel::Info, "Set Open RPlayer as your default player", Some(steps), &["OK"], cx));
            })
            .child(surface)
            .when(self.loading, |root| root.child(overlay("Loading…".into())))
            .when(self.downloading_update, |root| {
                root.child(overlay("Downloading update…".into()))
            })
            .when_some(self.error.clone(), |root, error| {
                root.child(
                    div()
                        .absolute()
                        .inset_0()
                        .flex()
                        .flex_col()
                        .items_center()
                        .justify_center()
                        .gap_3()
                        .px_8()
                        .text_color(white())
                        .child(Icon::default().path("icons/triangle-alert.svg").size(px(48.)).text_color(rgb(0xef4444)))
                        .child(error),
                )
            })
            .when_some(self.feedback.clone(), |root, (label, _)| root.child(overlay(label)))
            .when(self.has_media() && self.controls_visible, |root| root.child(self.controls(cx)))
            .when(self.has_media() && self.controls_visible && self.speed_menu, |root| root.child(self.speed_menu(cx)))
            .when_some(self.url_input.as_ref().map(|(input, _)| input.clone()), |root, input| {
                root.child(self.url_dialog(&input, cx))
            })
    }
}

/// Frees the texture of the frame a window drew before `next`. Doing it at draw
/// time keeps memory flat even while a hidden window receives frames.
pub fn swap_drawn(
    drawn: &mut Option<Arc<RenderImage>>,
    next: Option<Arc<RenderImage>>,
    window: &mut Window,
    cx: &mut gpui::App,
) {
    if let Some(old) = std::mem::replace(drawn, next)
        && drawn.as_ref().is_none_or(|new| new.id != old.id)
    {
        cx.drop_image(old, Some(window));
    }
}

/// Large centred text that lets clicks through.
fn overlay(text: SharedString) -> impl IntoElement {
    div().absolute().inset_0().flex().items_center().justify_center().child(
        div()
            .p_4()
            .rounded_lg()
            .bg(black().opacity(0.7))
            .text_color(white())
            .text_2xl()
            .font_weight(FontWeight::SEMIBOLD)
            .child(text),
    )
}

/// Size the video takes inside `screen`, without scaling above its own size.
fn fit((width, height): (u32, u32), screen: (f32, f32)) -> (u32, u32) {
    let scale = (screen.0 / width as f32).min(screen.1 / height as f32).min(1.0);
    (
        (width as f32 * scale).round() as u32,
        (height as f32 * scale).round() as u32,
    )
}

pub fn format_time(seconds: f64) -> String {
    let total = if seconds.is_finite() {
        seconds.max(0.0) as u64
    } else {
        0
    };
    let (hours, minutes, seconds) = (total / 3600, total % 3600 / 60, total % 60);
    if hours > 0 {
        format!("{hours}:{minutes:02}:{seconds:02}")
    } else {
        format!("{minutes}:{seconds:02}")
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use gpui::{AppContext, TestAppContext};
    use gpui_component::Root;

    use gpui::{Entity, Modifiers, MouseButton, VisualTestContext, point, px};

    fn player_window(cx: &mut TestAppContext) -> (Entity<PlayerView>, &mut VisualTestContext) {
        cx.update(|cx| {
            gpui_component::init(cx);
            crate::bind_keys(cx);
        });
        let mut view = None;
        let (_, cx) = cx.add_window_view(|window, cx| {
            let player = cx.new(|cx| PlayerView::new(window, cx));
            view = Some(player.clone());
            Root::new(player, window, cx)
        });
        cx.run_until_parked();
        (view.unwrap(), cx)
    }

    /// Pretends a 100 second video is loaded, so that the controls appear.
    fn pretend_loaded(view: &Entity<PlayerView>, cx: &mut VisualTestContext) {
        view.update(cx, |view, cx| {
            view.media = Some(Source::Web("https://example.test/video.mp4".into()));
            view.duration = 100.0;
            view.video_size = Some((1280, 720));
            cx.notify();
        });
        cx.run_until_parked();
    }

    fn click(cx: &mut VisualTestContext, selector: &'static str, along: f32) {
        let bounds = cx
            .debug_bounds(selector)
            .unwrap_or_else(|| panic!("{selector} is not on screen"));
        let position = point(bounds.left() + bounds.size.width * along, bounds.center().y);
        cx.simulate_mouse_down(position, MouseButton::Left, Modifiers::default());
        cx.simulate_mouse_up(position, MouseButton::Left, Modifiers::default());
        cx.run_until_parked();
    }

    #[gpui::test]
    fn shortcuts_drive_the_player_but_not_while_typing(cx: &mut TestAppContext) {
        let (view, cx) = player_window(cx);

        cx.simulate_keystrokes("] ] down down up");
        view.read_with(cx, |view, _| {
            assert_eq!(view.speed, 1.5);
            assert!((view.volume - 0.9).abs() < 1e-9, "volume {}", view.volume);
        });

        cx.simulate_keystrokes(if cfg!(target_os = "macos") { "cmd-u" } else { "ctrl-u" });
        cx.run_until_parked();
        cx.simulate_keystrokes("[ down space");
        view.read_with(cx, |view, _| {
            assert!(view.url_input.is_some());
            assert_eq!(view.speed, 1.5, "typing must not change the speed");
        });

        cx.simulate_keystrokes("escape [");
        view.read_with(cx, |view, _| {
            assert!(view.url_input.is_none());
            assert_eq!(view.speed, 1.25);
        });
    }

    #[gpui::test]
    fn the_control_bar_responds_to_the_mouse(cx: &mut TestAppContext) {
        let (view, cx) = player_window(cx);
        pretend_loaded(&view, cx);

        click(cx, "timeline", 0.25);
        view.read_with(cx, |view, _| {
            assert!((view.time - 25.0).abs() < 0.5, "time {}", view.time)
        });

        click(cx, "volume", 0.5);
        view.read_with(cx, |view, _| {
            assert!((view.volume - 0.5).abs() < 0.02, "volume {}", view.volume)
        });

        click(cx, "speed", 0.5);
        click(cx, "speed-1.75", 0.5);
        view.read_with(cx, |view, _| {
            assert_eq!(view.speed, 1.75);
            assert!(!view.speed_menu);
        });

        // Dragging past the end of the bar, and off it, still seeks.
        let bar = cx.debug_bounds("timeline").unwrap();
        cx.simulate_mouse_down(bar.center(), MouseButton::Left, Modifiers::default());
        let beyond = point(bar.right() + px(10.), bar.top() - px(200.));
        cx.simulate_mouse_move(beyond, MouseButton::Left, Modifiers::default());
        cx.simulate_mouse_up(beyond, MouseButton::Left, Modifiers::default());
        view.read_with(cx, |view, _| {
            assert_eq!(view.time, 100.0);
            assert!(view.scrub.is_none());
        });

        view.update(cx, |view, cx| view.set_paused(false, cx));
        click(cx, "play", 0.5);
        view.read_with(cx, |view, _| assert!(view.paused));
    }

    #[gpui::test]
    fn the_mini_window_opens_returns_and_closes(cx: &mut TestAppContext) {
        let (view, cx) = player_window(cx);
        pretend_loaded(&view, cx);
        let windows = |cx: &mut VisualTestContext| cx.update(|_, cx| cx.windows().len());

        click(cx, "pip-toggle", 0.5);
        assert_eq!(windows(cx), 2);
        view.read_with(cx, |view, _| assert!(view.pip_active && view.pip_window.is_some()));

        // Returning keeps playing.
        click(cx, "pip-toggle", 0.5);
        assert_eq!(windows(cx), 1);
        view.read_with(cx, |view, _| assert!(!view.pip_active && !view.paused));

        // Dismissing it pauses, as macOS does.
        click(cx, "pip-toggle", 0.5);
        view.update(cx, |view, cx| view.close_pip(true, cx));
        cx.run_until_parked();
        assert_eq!(windows(cx), 1);
        view.read_with(cx, |view, _| assert!(!view.pip_active && view.paused));
    }

    #[test]
    fn formats_time_and_fits_video() {
        assert_eq!(format_time(f64::NAN), "0:00");
        assert_eq!(format_time(65.9), "1:05");
        assert_eq!(format_time(3661.0), "1:01:01");
        assert_eq!(fit((3840, 2160), (2560.0, 1440.0)), (2560, 1440));
        assert_eq!(fit((640, 480), (2560.0, 1440.0)), (640, 480));
        assert_eq!(fit((1920, 800), (960.0, 960.0)), (960, 400));
    }
}
