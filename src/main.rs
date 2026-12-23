#![cfg_attr(all(target_os = "windows", not(debug_assertions)), windows_subsystem = "windows")]

mod assets;
mod history;
mod pip;
mod player;
mod source;
mod update;
mod view;
mod widgets;

use gpui::{
    App, AppContext, AsyncApp, Bounds, Entity, KeyBinding, Menu, MenuItem, OsAction, TitlebarOptions, WeakEntity,
    WindowBounds, WindowHandle, WindowOptions, px, size,
};
use gpui_component::{
    Root, Theme, ThemeMode,
    input::{Copy, Cut, Paste, Redo, SelectAll, Undo},
};

use view::*;

/// Something that needs the player window, opening it if it was closed. They are
/// handled one at a time, so two of them cannot open two windows.
enum Request {
    Show,
    Open(String),
    ChooseFile,
    EnterUrl,
    /// True when the user asked, so that "up to date" and errors are shown too.
    CheckForUpdates(bool),
}

type Player = (WindowHandle<Root>, WeakEntity<PlayerView>);

fn main() {
    // Files opened from the OS (macOS) arrive as events; elsewhere as arguments.
    let (send, requests) = async_channel::unbounded::<Request>();
    let _ = send.try_send(match std::env::args_os().nth(1) {
        Some(argument) => Request::Open(argument.to_string_lossy().into_owned()),
        None => Request::Show,
    });
    let _ = send.try_send(Request::CheckForUpdates(false));

    let application = gpui_platform::application().with_assets(assets::Assets);
    let opened = send.clone();
    application.on_open_urls(move |urls| {
        for url in urls {
            let _ = opened.try_send(Request::Open(url));
        }
    });
    // A click on the Dock icon after the window was closed.
    let reopened = send.clone();
    application.on_reopen(move |_| {
        let _ = reopened.try_send(Request::Show);
    });

    application.run(move |cx: &mut App| {
        gpui_component::init(cx);
        Theme::change(ThemeMode::Dark, None, cx);
        bind_keys(cx);
        set_menus(cx);
        cx.on_action(|_: &Quit, cx| cx.quit());
        cx.on_action(|_: &Hide, cx| cx.hide());
        cx.on_action(|_: &HideOthers, cx| cx.hide_other_apps());
        cx.on_action(|_: &ShowAll, cx| cx.unhide_other_apps());
        // With no window open these still have to work from the menu bar.
        let choose = send.clone();
        cx.on_action(move |_: &OpenFile, _| {
            let _ = choose.try_send(Request::ChooseFile);
        });
        let enter = send.clone();
        cx.on_action(move |_: &OpenUrl, _| {
            let _ = enter.try_send(Request::EnterUrl);
        });
        let check = send.clone();
        cx.on_action(move |_: &CheckForUpdates, _| {
            let _ = check.try_send(Request::CheckForUpdates(true));
        });
        cx.activate(true);

        cx.spawn(async move |cx| {
            let mut current = None;
            while let Ok(request) = requests.recv().await {
                let Some((window, view)) = player_window(&mut current, cx).await else {
                    continue;
                };
                let handled = window.update(cx, |_, window, cx| {
                    window.activate_window();
                    view.update(cx, |view, cx| match request {
                        Request::Show => {}
                        Request::Open(text) => view.open_text(&text, cx),
                        Request::ChooseFile => view.open_file(cx),
                        Request::EnterUrl => view.show_url_input(window, cx),
                        Request::CheckForUpdates(asked) => view.check_for_updates(asked, window, cx),
                    });
                });
                if let Err(error) = handled {
                    eprintln!("could not reach the player window: {error}");
                }
            }
        })
        .detach();
    });
}

/// The open player window, or a new one.
async fn player_window(
    current: &mut Option<Player>,
    cx: &mut AsyncApp,
) -> Option<(WindowHandle<Root>, Entity<PlayerView>)> {
    if let Some((window, view)) = current
        && let Some(view) = view.upgrade()
    {
        return Some((*window, view));
    }

    let (created, player) = async_channel::bounded(1);
    let opening = cx.update(|cx| {
        let options = WindowOptions {
            window_bounds: Some(WindowBounds::Windowed(Bounds::centered(
                None,
                size(px(1280.), px(720.)),
                cx,
            ))),
            window_min_size: Some(size(px(800.), px(600.))),
            titlebar: Some(TitlebarOptions {
                title: Some("Open RPlayer".into()),
                ..Default::default()
            }),
            ..Default::default()
        };
        cx.open_window(options, move |window, cx| {
            let player = cx.new(|cx| PlayerView::new(window, cx));
            let _ = created.try_send(player.clone());
            cx.new(|cx| Root::new(player, window, cx))
        })
    });
    let window = match opening.await {
        Ok(window) => window,
        Err(error) => {
            eprintln!("could not open the window: {error}");
            return None;
        }
    };
    let view = player.try_recv().ok()?;
    *current = Some((window, view.downgrade()));
    Some((window, view))
}

fn bind_keys(cx: &mut App) {
    // Plain keys must not fire while the user is typing a URL.
    let player = Some("Player && !Input");
    let mac = cfg!(target_os = "macos");
    let command = |mac_keys, other_keys| if mac { mac_keys } else { other_keys };
    cx.bind_keys([
        KeyBinding::new("space", PlayPause, player),
        KeyBinding::new("right", SeekForward, player),
        KeyBinding::new("left", SeekBackward, player),
        KeyBinding::new("up", VolumeUp, player),
        KeyBinding::new("down", VolumeDown, player),
        KeyBinding::new("]", SpeedUp, player),
        KeyBinding::new("[", SpeedDown, player),
        KeyBinding::new("\\", NormalSpeed, player),
        KeyBinding::new("f", ToggleFullscreen, player),
        KeyBinding::new("escape", Cancel, Some("Player")),
        KeyBinding::new(command("cmd-o", "ctrl-o"), OpenFile, None),
        KeyBinding::new(command("cmd-u", "ctrl-u"), OpenUrl, None),
        KeyBinding::new(command("cmd-w", "ctrl-w"), CloseWindow, None),
        KeyBinding::new(command("cmd-q", "ctrl-q"), Quit, None),
    ]);
    if mac {
        cx.bind_keys([
            KeyBinding::new("cmd-m", Minimize, None),
            KeyBinding::new("cmd-h", Hide, None),
            KeyBinding::new("alt-cmd-h", HideOthers, None),
            KeyBinding::new("ctrl-cmd-f", ToggleFullscreen, None),
        ]);
    }
}

/// The macOS menu bar, with the same menus as Open MPlayer. Other platforms use
/// the same actions through shortcuts.
fn set_menus(cx: &mut App) {
    let menu = |name: &'static str, items| Menu {
        name: name.into(),
        items,
        disabled: false,
    };
    cx.set_menus([
        menu(
            "Open RPlayer",
            vec![
                MenuItem::action("About Open RPlayer", About),
                MenuItem::action("Check for Updates...", CheckForUpdates),
                MenuItem::separator(),
                MenuItem::action("Hide Open RPlayer", Hide),
                MenuItem::action("Hide Others", HideOthers),
                MenuItem::action("Show All", ShowAll),
                MenuItem::separator(),
                MenuItem::action("Quit Open RPlayer", Quit),
            ],
        ),
        menu(
            "File",
            vec![
                MenuItem::action("Open...", OpenFile),
                MenuItem::action("Open URL...", OpenUrl),
                MenuItem::separator(),
                MenuItem::action("Set as Default Player...", DefaultPlayerHelp),
                MenuItem::separator(),
                MenuItem::action("Close Window", CloseWindow),
            ],
        ),
        menu(
            "Edit",
            vec![
                MenuItem::os_action("Undo", Undo, OsAction::Undo),
                MenuItem::os_action("Redo", Redo, OsAction::Redo),
                MenuItem::separator(),
                MenuItem::os_action("Cut", Cut, OsAction::Cut),
                MenuItem::os_action("Copy", Copy, OsAction::Copy),
                MenuItem::os_action("Paste", Paste, OsAction::Paste),
                MenuItem::os_action("Select All", SelectAll, OsAction::SelectAll),
            ],
        ),
        menu("View", vec![MenuItem::action("Enter Full Screen", ToggleFullscreen)]),
        menu(
            "Playback",
            vec![
                MenuItem::action("Play/Pause", PlayPause),
                MenuItem::separator(),
                MenuItem::action("Seek Forward", SeekForward),
                MenuItem::action("Seek Backward", SeekBackward),
                MenuItem::separator(),
                MenuItem::action("Volume Up", VolumeUp),
                MenuItem::action("Volume Down", VolumeDown),
                MenuItem::separator(),
                MenuItem::action("Speed Up", SpeedUp),
                MenuItem::action("Speed Down", SpeedDown),
                MenuItem::action("Normal Speed", NormalSpeed),
                MenuItem::separator(),
                MenuItem::action("Picture in Picture", TogglePip),
            ],
        ),
        menu(
            "Window",
            vec![MenuItem::action("Minimize", Minimize), MenuItem::action("Zoom", Zoom)],
        ),
        menu("Help", vec![MenuItem::action("Open RPlayer Help", ShowHelp)]),
    ]);
}
