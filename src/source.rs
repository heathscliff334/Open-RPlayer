//! What the user asked to play: a local file or a web stream.

use std::path::PathBuf;

#[derive(Clone, Debug, PartialEq)]
pub enum Source {
    File(PathBuf),
    Web(String),
}

impl Source {
    /// Accepts paths, `file://` URLs and `http(s)://` URLs. Other schemes are refused,
    /// because libmpv would also open things like `edl://` and `av://`.
    pub fn parse(text: &str) -> Option<Self> {
        let text = text.trim();
        if text.is_empty() {
            return None;
        }
        match text.split_once("://") {
            Some((scheme, _)) if scheme.eq_ignore_ascii_case("http") || scheme.eq_ignore_ascii_case("https") => {
                Some(Self::Web(text.into()))
            }
            Some((scheme, _)) if scheme.eq_ignore_ascii_case("file") => {
                url::Url::parse(text).ok()?.to_file_path().ok().map(Self::File)
            }
            Some(_) => None,
            None => std::path::absolute(text).ok().map(Self::File),
        }
    }

    pub fn name(&self) -> String {
        match self {
            Self::File(path) => path
                .file_name()
                .unwrap_or(path.as_os_str())
                .to_string_lossy()
                .into_owned(),
            Self::Web(url) => url.clone(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[cfg(unix)]
    #[test]
    fn parses_only_files_and_web_streams() {
        assert_eq!(
            Source::parse("file:///tmp/a%20b.mkv"),
            Some(Source::File("/tmp/a b.mkv".into()))
        );
        assert_eq!(Source::parse("/tmp/a b.mkv"), Some(Source::File("/tmp/a b.mkv".into())));
        assert_eq!(
            Source::parse(" HTTPS://x.test/v.mp4 "),
            Some(Source::Web("HTTPS://x.test/v.mp4".into()))
        );
        assert_eq!(Source::parse("edl://whatever"), None);
        assert_eq!(Source::parse("av://lavfi:testsrc"), None);
        assert_eq!(Source::parse("  "), None);
    }
}
