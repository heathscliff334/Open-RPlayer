//! Resume positions, kept in a small JSON file and keyed by file path.

use std::{
    collections::HashMap,
    fs,
    path::{Path, PathBuf},
    time::{SystemTime, UNIX_EPOCH},
};

const MAX_AGE_SECS: u64 = 30 * 24 * 60 * 60;

/// path -> (position in seconds, file size, saved at)
type Entries = HashMap<String, (f64, u64, u64)>;

pub struct History {
    file: PathBuf,
    entries: Entries,
}

impl History {
    pub fn load(file: PathBuf) -> Self {
        let mut entries: Entries = fs::read(&file)
            .ok()
            .and_then(|bytes| serde_json::from_slice(&bytes).ok())
            .unwrap_or_default();
        let oldest = now().saturating_sub(MAX_AGE_SECS);
        entries.retain(|path, (_, _, saved)| *saved >= oldest && Path::new(path).exists());
        Self { file, entries }
    }

    pub fn default_file() -> PathBuf {
        let var = |name| std::env::var_os(name).map(PathBuf::from);
        let base = if cfg!(target_os = "windows") {
            var("APPDATA")
        } else if cfg!(target_os = "macos") {
            var("HOME").map(|home| home.join("Library/Application Support"))
        } else {
            var("XDG_DATA_HOME").or_else(|| var("HOME").map(|home| home.join(".local/share")))
        };
        base.unwrap_or_else(std::env::temp_dir).join("OpenRPlayer/history.json")
    }

    /// Remembers a position between 5% and 95%; outside that range the file starts over.
    pub fn save(&mut self, path: &Path, position: f64, duration: f64) {
        if duration <= 0.0 || position <= 0.0 {
            return;
        }
        let key = path.to_string_lossy().into_owned();
        let progress = position / duration;
        if progress > 0.05 && progress < 0.95 {
            self.entries.insert(key, (position, size(path), now()));
        } else if self.entries.remove(&key).is_none() {
            return;
        }
        if let Err(error) = self.write() {
            eprintln!("could not save playback history: {error}");
        }
    }

    pub fn position(&self, path: &Path) -> Option<f64> {
        let (position, saved_size, _) = self.entries.get(path.to_string_lossy().as_ref())?;
        (*saved_size == size(path)).then_some(*position)
    }

    fn write(&self) -> std::io::Result<()> {
        if let Some(dir) = self.file.parent() {
            fs::create_dir_all(dir)?;
        }
        // Rename so a crash mid-write cannot leave a truncated file.
        let partial = self.file.with_extension("tmp");
        fs::write(&partial, serde_json::to_vec(&self.entries)?)?;
        fs::rename(partial, &self.file)
    }
}

fn size(path: &Path) -> u64 {
    fs::metadata(path).map(|meta| meta.len()).unwrap_or(0)
}

fn now() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn survives_reload_and_forgets_finished_files() {
        let dir = std::env::temp_dir().join(format!("rplayer-history-{}", std::process::id()));
        fs::create_dir_all(&dir).unwrap();
        let (file, video) = (dir.join("history.json"), dir.join("a video.mkv"));
        fs::write(&video, b"123").unwrap();

        let mut history = History::load(file.clone());
        history.save(&video, 2.0, 100.0);
        assert_eq!(history.position(&video), None, "below 5%");
        history.save(&video, 50.0, 100.0);
        assert_eq!(History::load(file.clone()).position(&video), Some(50.0));

        fs::write(&video, b"different size").unwrap();
        assert_eq!(History::load(file.clone()).position(&video), None, "file replaced");

        history.save(&video, 99.0, 100.0);
        assert_eq!(History::load(file).position(&video), None, "finished");
        fs::remove_dir_all(dir).unwrap();
    }
}
