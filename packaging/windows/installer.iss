; Built by .github/workflows/release.yml:
;   iscc /DAppVersion=1.2.3 /DMpvDir=C:\path\with\libmpv-2.dll packaging\windows\installer.iss
[Setup]
AppId={{7C0B3F52-6E0C-4D8E-9B1A-2F5D3C9E8A41}
AppName=Open RPlayer
AppVersion={#AppVersion}
AppPublisher=Open RPlayer
AppPublisherURL=https://github.com/heathscliff334/Open-RPlayer
; Installed for the current user, so neither installing nor updating asks for an administrator.
PrivilegesRequired=lowest
DefaultDirName={autopf}\Open RPlayer
DisableProgramGroupPage=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir=..\..\target\release
OutputBaseFilename=OpenRPlayer-{#AppVersion}-x64-setup
SetupIconFile=app.ico
UninstallDisplayIcon={app}\open-rplayer.exe
UninstallDisplayName=Open RPlayer
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
CloseApplications=yes
ChangesAssociations=yes

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; Flags: unchecked
Name: "openwith"; Description: "Offer Open RPlayer in ""Open with"" for video and audio files"

[Files]
Source: "..\..\target\release\open-rplayer.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#MpvDir}\libmpv-2.dll"; DestDir: "{app}"; Flags: ignoreversion
; Only where Windows has none: a driver's own loader is newer and should be used.
Source: "{#MpvDir}\vulkan-1.dll"; DestDir: "{app}"; Flags: ignoreversion; Check: not FileExists(ExpandConstant('{sys}\vulkan-1.dll'))
Source: "{#MpvDir}\VulkanRT-License.txt"; DestDir: "{app}\licenses"; Flags: ignoreversion
Source: "..\..\LICENSE"; DestDir: "{app}\licenses"; Flags: ignoreversion
Source: "..\THIRD-PARTY-NOTICES.md"; DestDir: "{app}\licenses"; Flags: ignoreversion
Source: "{#MpvDir}\LICENSE.GPL"; DestDir: "{app}\licenses"; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\Open RPlayer"; Filename: "{app}\open-rplayer.exe"
Name: "{autodesktop}\Open RPlayer"; Filename: "{app}\open-rplayer.exe"; Tasks: desktopicon

[Registry]
Root: HKA; Subkey: "Software\Classes\OpenRPlayer.Media"; ValueType: string; ValueData: "Media file"; Flags: uninsdeletekey; Tasks: openwith
Root: HKA; Subkey: "Software\Classes\OpenRPlayer.Media\DefaultIcon"; ValueType: string; ValueData: "{app}\open-rplayer.exe,0"; Tasks: openwith
Root: HKA; Subkey: "Software\Classes\OpenRPlayer.Media\shell\open\command"; ValueType: string; ValueData: """{app}\open-rplayer.exe"" ""%1"""; Tasks: openwith
#define Extension(str Name) \
  'Root: HKA; Subkey: "Software\Classes\.' + Name + '\OpenWithProgids"; ValueType: string; ValueName: "OpenRPlayer.Media"; ValueData: ""; Flags: uninsdeletevalue; Tasks: openwith'
#emit Extension("mp4")
#emit Extension("m4v")
#emit Extension("mkv")
#emit Extension("webm")
#emit Extension("avi")
#emit Extension("mov")
#emit Extension("mpg")
#emit Extension("mpeg")
#emit Extension("ts")
#emit Extension("m2ts")
#emit Extension("wmv")
#emit Extension("flv")
#emit Extension("mp3")
#emit Extension("m4a")
#emit Extension("aac")
#emit Extension("flac")
#emit Extension("wav")
#emit Extension("ogg")
#emit Extension("opus")

[Run]
Filename: "{app}\open-rplayer.exe"; Description: "Start Open RPlayer"; Flags: nowait postinstall skipifsilent
; An update runs silently: start the new version again.
Filename: "{app}\open-rplayer.exe"; Flags: nowait; Check: WizardSilent
