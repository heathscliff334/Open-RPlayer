//! libmpv: playback control on the UI thread, frame rendering on its own thread.

use std::{
    ffi::c_void,
    ptr,
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
        mpsc::{Receiver, SyncSender, sync_channel},
    },
    time::Duration,
};

use gpui::RenderImage;
use libmpv2::{Mpv, events::Event};
use libmpv2_sys as sys;

/// Render size that tells the render thread to exit.
const STOP: u64 = u64::MAX;

pub struct Player {
    mpv: Arc<Mpv>,
    target: Arc<AtomicU64>,
    wake: SyncSender<()>,
}

pub enum PlayerEvent {
    Loaded,
    Failed(String),
}

struct RenderContext(*mut sys::mpv_render_context, *mut SyncSender<()>);
// SAFETY: after creation the context is only used by the render thread.
unsafe impl Send for RenderContext {}

impl Player {
    /// The receiver yields decoded frames; only the newest is kept.
    pub fn new() -> Result<(Self, async_channel::Receiver<Arc<RenderImage>>), String> {
        let mpv = Mpv::with_initializer(|init| {
            init.set_option("vo", "libmpv")?;
            // Cheaper scaling and dithering for the software renderer.
            init.set_option("profile", "sw-fast")?;
            // shortcut: decoded frames are copied back to memory for software rendering;
            // a per-platform GPU render path would remove the copy if 4K60 needs it.
            init.set_option("hwdec", "auto-copy-safe")?;
            init.set_option("keep-open", "yes")?;
            init.set_option("audio-display", "no")?;
            init.set_option("ytdl", "no")?;
            // The bundled libmpv has no certificate list of its own for HTTPS streams.
            #[cfg(target_os = "macos")]
            init.set_option("tls-ca-file", "/etc/ssl/cert.pem")?;
            Ok(())
        })
        .map_err(|error| format!("could not start libmpv: {error}"))?;
        let mpv = Arc::new(mpv);

        let mut context = ptr::null_mut();
        let mut params = [
            param(
                sys::mpv_render_param_type_MPV_RENDER_PARAM_API_TYPE,
                c"sw".as_ptr() as *mut c_void,
            ),
            param(sys::mpv_render_param_type_MPV_RENDER_PARAM_INVALID, ptr::null_mut()),
        ];
        // SAFETY: `params` is terminated and `mpv.ctx` is a live handle.
        let status = unsafe { sys::mpv_render_context_create(&mut context, mpv.ctx.as_ptr(), params.as_mut_ptr()) };
        if status < 0 {
            return Err(format!("could not create the video renderer (mpv error {status})"));
        }

        let (wake, woken) = sync_channel(1);
        // Owned by the render thread, which frees it after the context that uses it.
        let callback_data = Box::into_raw(Box::new(wake.clone()));
        // SAFETY: the callback only touches the sender, which outlives the context.
        unsafe { sys::mpv_render_context_set_update_callback(context, Some(on_update), callback_data.cast()) };

        let target = Arc::new(AtomicU64::new(0));
        let (frames, received) = async_channel::bounded(1);
        let (context, keep_alive, size) = (RenderContext(context, callback_data), mpv.clone(), target.clone());
        std::thread::Builder::new()
            .name("video-render".into())
            .spawn(move || {
                render_loop(context, woken, size, frames);
                drop(keep_alive);
            })
            .map_err(|error| error.to_string())?;

        Ok((Self { mpv, target, wake }, received))
    }

    pub fn load(&self, source: &str) -> Result<(), String> {
        self.set("pause", false);
        self.mpv
            .command("loadfile", &[source])
            .map_err(|error| error.to_string())
    }

    /// Size in pixels to render at; 0 stops producing frames.
    pub fn set_render_size(&self, width: u32, height: u32) {
        let packed = u64::from(width) << 32 | u64::from(height);
        if self.target.swap(packed, Ordering::Relaxed) != packed {
            let _ = self.wake.try_send(());
        }
    }

    pub fn set_paused(&self, paused: bool) {
        self.set("pause", paused);
    }

    pub fn seek(&self, seconds: f64) {
        // Fails harmlessly while nothing is loaded.
        let _ = self.mpv.command("seek", &[&format!("{seconds:.3}"), "absolute+exact"]);
    }

    /// 0.0 to 1.0
    pub fn set_volume(&self, volume: f64) {
        self.set("volume", volume * 100.0);
    }

    pub fn set_speed(&self, speed: f64) {
        self.set("speed", speed);
    }

    pub fn time(&self) -> f64 {
        self.mpv.get_property("time-pos").unwrap_or(0.0)
    }

    pub fn duration(&self) -> f64 {
        self.mpv.get_property("duration").unwrap_or(0.0)
    }

    pub fn paused(&self) -> bool {
        self.mpv.get_property("pause").unwrap_or(false)
    }

    pub fn ended(&self) -> bool {
        self.mpv.get_property("eof-reached").unwrap_or(false)
    }

    /// Display size of the video, or `None` for audio and while loading.
    pub fn video_size(&self) -> Option<(u32, u32)> {
        let get = |name| self.mpv.get_property::<i64>(name).ok().filter(|v| *v > 0);
        Some((get("dwidth")? as u32, get("dheight")? as u32))
    }

    pub fn poll_events(&self) -> Vec<PlayerEvent> {
        let mut events = Vec::new();
        while let Some(event) = self.mpv.wait_event(0.0) {
            match event {
                Ok(Event::FileLoaded) => events.push(PlayerEvent::Loaded),
                Err(error) => events.push(PlayerEvent::Failed(error.to_string())),
                Ok(_) => {}
            }
        }
        events
    }

    fn set<T: libmpv2::SetData>(&self, name: &str, value: T) {
        if let Err(error) = self.mpv.set_property(name, value) {
            eprintln!("mpv: could not set {name}: {error}");
        }
    }
}

impl Drop for Player {
    fn drop(&mut self) {
        self.set("pause", true);
        self.target.store(STOP, Ordering::Relaxed);
        let _ = self.wake.try_send(());
    }
}

fn param(type_: sys::mpv_render_param_type, data: *mut c_void) -> sys::mpv_render_param {
    sys::mpv_render_param { type_, data }
}

unsafe extern "C" fn on_update(data: *mut c_void) {
    // SAFETY: `data` is the sender boxed in `Player::new`.
    let wake = unsafe { &*data.cast::<SyncSender<()>>() };
    let _ = wake.try_send(());
}

fn render_loop(
    context: RenderContext,
    woken: Receiver<()>,
    target: Arc<AtomicU64>,
    frames: async_channel::Sender<Arc<RenderImage>>,
) {
    let mut last_size = (0, 0);
    let mut scratch = Vec::new();
    loop {
        let _ = woken.recv_timeout(Duration::from_millis(100));
        if target.load(Ordering::Relaxed) == STOP {
            // SAFETY: the context is freed once, here; no callback runs after that.
            unsafe {
                sys::mpv_render_context_free(context.0);
                drop(Box::from_raw(context.1));
            }
            return;
        }
        // SAFETY: the context is live and owned by this thread.
        let flags = unsafe { sys::mpv_render_context_update(context.0) };
        let new_frame = flags & u64::from(sys::mpv_render_update_flag_MPV_RENDER_UPDATE_FRAME) != 0;
        let packed = target.load(Ordering::Relaxed);
        let size = ((packed >> 32) as u32, packed as u32);

        if size.0 == 0 || size.1 == 0 {
            if new_frame {
                skip_frame(&context);
            }
            continue;
        }
        if !new_frame && size == last_size {
            continue;
        }
        last_size = size;
        if let Some(image) = render(&context, size, &mut scratch) {
            // Fails only while the player is being dropped.
            let _ = frames.force_send(image);
        }
    }
}

/// Tells mpv the frame was taken, so playback does not stall waiting for us.
fn skip_frame(context: &RenderContext) {
    let mut skip: i32 = 1;
    let mut params = [
        param(
            sys::mpv_render_param_type_MPV_RENDER_PARAM_SKIP_RENDERING,
            (&raw mut skip).cast(),
        ),
        param(sys::mpv_render_param_type_MPV_RENDER_PARAM_INVALID, ptr::null_mut()),
    ];
    // SAFETY: `params` is terminated and `skip` outlives the call.
    unsafe { sys::mpv_render_context_render(context.0, params.as_mut_ptr()) };
}

fn render(context: &RenderContext, (width, height): (u32, u32), scratch: &mut Vec<u8>) -> Option<Arc<RenderImage>> {
    // A 64-byte aligned stride and pointer let mpv use its SIMD paths.
    let width = width.next_multiple_of(16);
    let mut stride = width as usize * 4;
    let length = stride * height as usize;
    scratch.resize(length + 64, 0);
    let offset = scratch.as_ptr().align_offset(64);
    let pixels = &mut scratch[offset..offset + length];

    let mut size = [width as i32, height as i32];
    let mut params = [
        param(
            sys::mpv_render_param_type_MPV_RENDER_PARAM_SW_SIZE,
            size.as_mut_ptr().cast(),
        ),
        param(
            sys::mpv_render_param_type_MPV_RENDER_PARAM_SW_FORMAT,
            c"bgr0".as_ptr() as *mut c_void,
        ),
        param(
            sys::mpv_render_param_type_MPV_RENDER_PARAM_SW_STRIDE,
            (&raw mut stride).cast(),
        ),
        param(
            sys::mpv_render_param_type_MPV_RENDER_PARAM_SW_POINTER,
            pixels.as_mut_ptr().cast(),
        ),
        param(sys::mpv_render_param_type_MPV_RENDER_PARAM_INVALID, ptr::null_mut()),
    ];
    // SAFETY: the buffer holds `stride * height` bytes and every parameter outlives the call.
    if unsafe { sys::mpv_render_context_render(context.0, params.as_mut_ptr()) } < 0 {
        return None;
    }

    let mut bgra = pixels.to_vec();
    // "bgr0" leaves the fourth byte zero, which GPUI would read as transparent.
    bgra.as_chunks_mut::<4>().0.iter_mut().for_each(|pixel| pixel[3] = 255);
    let buffer = image::RgbaImage::from_raw(width, height, bgra)?;
    Some(Arc::new(RenderImage::new(vec![image::Frame::new(buffer)])))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reports_a_file_it_cannot_play() {
        let file = std::env::temp_dir().join(format!("rplayer-broken-{}.mkv", std::process::id()));
        std::fs::write(&file, b"not a video").unwrap();
        let (player, _frames) = Player::new().unwrap();
        player.load(file.to_str().unwrap()).unwrap();

        let started = std::time::Instant::now();
        let failed = loop {
            if player.poll_events().iter().any(|e| matches!(e, PlayerEvent::Failed(_))) {
                break true;
            }
            if started.elapsed() > Duration::from_secs(10) {
                break false;
            }
            std::thread::sleep(Duration::from_millis(20));
        };
        std::fs::remove_file(file).unwrap();
        assert!(failed);
    }
}
