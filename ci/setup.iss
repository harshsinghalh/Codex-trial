[Setup]
AppId=app.voxaegis.live
AppName=VoxAegis
AppVersion=0.3.0
DefaultDirName={localappdata}\Programs\VoxAegis
DefaultGroupName=VoxAegis
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
PrivilegesRequired=lowest
UninstallDisplayIcon={app}\VoxAegis.exe
Compression=lzma2/max
SolidCompression=yes
OutputDir=..\out
OutputBaseFilename=VoxAegis
WizardStyle=modern
DisableProgramGroupPage=yes

[Files]
Source: "..\build\VoxAegis\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
Name: "{userprograms}\VoxAegis"; Filename: "{app}\VoxAegis.exe"

[Run]
Filename: "{app}\VoxAegis.exe"; Description: "Open VoxAegis"; Flags: postinstall nowait skipifsilent
