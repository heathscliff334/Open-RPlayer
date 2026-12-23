# Third-party software in the Open RPlayer installers

Open RPlayer's own code is under the MIT licence. The installers also contain libmpv and the
libraries it uses, including FFmpeg. These builds are under the **GNU General Public License**
(version 2 or later, and version 3 where a component requires it), so the installers as a whole
are distributed under the GPL.

- macOS: libraries from Homebrew, unmodified apart from their load paths. `components.txt`
  beside this file lists each one with its version and where its source and build recipe are.
  Their licence texts are in the folders beside it.
- Windows: `libmpv-2.dll` from the mpv Windows builds at
  <https://sourceforge.net/projects/mpv-player-windows/files/libmpv/>, built with
  <https://github.com/shinchiro/mpv-winbuild-cmake>. mpv source: <https://github.com/mpv-player/mpv>.
- Windows without a Vulkan loader of its own: `vulkan-1.dll` from the LunarG Vulkan runtime
  (Apache 2.0, `VulkanRT-License.txt`), <https://github.com/KhronosGroup/Vulkan-Loader>.

Source for Open RPlayer: <https://github.com/heathscliff334/Open-RPlayer>.
The Rust crates it is built from are listed in `Cargo.lock` in that repository.
