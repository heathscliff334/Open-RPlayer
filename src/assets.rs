//! The player's own filled icons, on top of the Lucide set that ships with GPUI Kit.

use std::borrow::Cow;

use gpui::{AssetSource, Result, SharedString};

pub struct Assets;

impl AssetSource for Assets {
    fn load(&self, path: &str) -> Result<Option<Cow<'static, [u8]>>> {
        let own: &'static [u8] = match path {
            "media/play.svg" => include_bytes!("../assets/icons/play.svg"),
            "media/pause.svg" => include_bytes!("../assets/icons/pause.svg"),
            "media/speaker-mute.svg" => include_bytes!("../assets/icons/speaker-mute.svg"),
            "media/speaker-1.svg" => include_bytes!("../assets/icons/speaker-1.svg"),
            "media/speaker-2.svg" => include_bytes!("../assets/icons/speaker-2.svg"),
            "media/speaker-3.svg" => include_bytes!("../assets/icons/speaker-3.svg"),
            "media/pip-enter.svg" => include_bytes!("../assets/icons/pip-enter.svg"),
            "media/pip-exit.svg" => include_bytes!("../assets/icons/pip-exit.svg"),
            "media/fullscreen.svg" => include_bytes!("../assets/icons/fullscreen.svg"),
            "media/chevron-down.svg" => include_bytes!("../assets/icons/chevron-down.svg"),
            "media/xmark.svg" => include_bytes!("../assets/icons/xmark.svg"),
            "media/back-10.svg" => include_bytes!("../assets/icons/back-10.svg"),
            "media/forward-10.svg" => include_bytes!("../assets/icons/forward-10.svg"),
            _ => return gpui_kit_assets::AllAssets.load(path),
        };
        Ok(Some(Cow::Borrowed(own)))
    }

    fn list(&self, path: &str) -> Result<Vec<SharedString>> {
        gpui_kit_assets::AllAssets.list(path)
    }
}
