#ifndef MyAppVersion
  #define MyAppVersion "1.0.0"
#endif

#ifndef SourceExe
  #define SourceExe "..\..\build\bin\mingwX64\releaseExecutable\release-installer.exe"
#endif

#ifndef OutputDir
  #define OutputDir "..\..\build\dist"
#endif

#define MyAppName "Release Installer"
#define MyAppExeName "release-installer.exe"
#define MyAppPublisher "volkanozdamar"
#define MyAppURL "https://github.com/volkanozdamar/repo-installer"

[Setup]
AppId={{8E92D6F0-3B61-4A18-9F42-0B8215E9C3A4}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppVerName={#MyAppName} {#MyAppVersion}
AppPublisher={#MyAppPublisher}
AppPublisherURL={#MyAppURL}
AppSupportURL={#MyAppURL}
AppUpdatesURL={#MyAppURL}
DefaultDirName={localappdata}\Programs\Release Installer
DefaultGroupName={#MyAppName}
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
ChangesEnvironment=yes
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir={#OutputDir}
OutputBaseFilename=release-installer-{#MyAppVersion}-windows-x64-setup

[Languages]
Name: "turkish"; MessagesFile: "compiler:Languages\Turkish.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "addtopath"; Description: "Komut satirinda 'release-installer' kullanmak icin PATH degiskenine ekle"; GroupDescription: "Sistem Entegrasyonu:"
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
Source: "{#SourceExe}"; DestDir: "{app}"; DestName: "{#MyAppExeName}"; Flags: ignoreversion

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"
Name: "{group}\{cm:UninstallProgram,{#MyAppName}}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; Tasks: desktopicon

[Registry]
Root: HKCU; Subkey: "Environment"; ValueType: expandsz; ValueName: "Path"; ValueData: "{olddata};{app}"; Tasks: addtopath; Check: NeedsAddPath(ExpandConstant('{app}'))

[Run]
Filename: "{app}\{#MyAppExeName}"; Description: "{#MyAppName} uygulamasini baslat"; Flags: nowait postinstall skipifsilent

[Code]
function NeedsAddPath(Param: string): boolean;
var
  OrigPath: string;
begin
  if not RegQueryStringValue(HKEY_CURRENT_USER, 'Environment', 'Path', OrigPath) then
  begin
    Result := True;
    exit;
  end;
  Result := Pos(';' + Uppercase(Param) + ';', ';' + Uppercase(OrigPath) + ';') = 0;
end;

procedure RemovePath(PathToRemove: string);
var
  OrigPath: string;
  NewPath: string;
  UpperOrig: string;
  UpperRemove: string;
  P: Integer;
begin
  if not RegQueryStringValue(HKEY_CURRENT_USER, 'Environment', 'Path', OrigPath) then
    exit;

  NewPath := OrigPath;
  UpperOrig := ';' + Uppercase(NewPath) + ';';
  UpperRemove := ';' + Uppercase(PathToRemove) + ';';
  P := Pos(UpperRemove, UpperOrig);
  if P > 0 then
  begin
    if P = 1 then
      Delete(NewPath, 1, Length(PathToRemove) + 1)
    else
      Delete(NewPath, P - 1, Length(PathToRemove) + 1);
    RegWriteExpandStringValue(HKEY_CURRENT_USER, 'Environment', 'Path', NewPath);
  end;
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usPostUninstall then
  begin
    RemovePath(ExpandConstant('{app}'));
  end;
end;
