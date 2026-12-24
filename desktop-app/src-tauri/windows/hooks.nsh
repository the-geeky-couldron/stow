; Stow 1.1 used a different installer. Remove it first so there are never two copies.
; Settings and backups are not touched.
!define STOW_OLD_KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\b3d231ec-0cca-5e97-99ae-085a2e310802"
!define STOW_OLD_DIR_KEY "Software\b3d231ec-0cca-5e97-99ae-085a2e310802"

!macro STOW_REMOVE_OLD ROOT MODE
  ReadRegStr $R8 ${ROOT} "${STOW_OLD_DIR_KEY}" "InstallLocation"
  ReadRegStr $R9 ${ROOT} "${STOW_OLD_KEY}" "UninstallString"
  ${If} $R8 != ""
  ${AndIf} $R9 != ""
  ${AndIf} ${FileExists} "$R8\Uninstall Stow.exe"
    ; Run a copy with _?= so that the installer waits until the old version is gone.
    CopyFiles /SILENT "$R8\Uninstall Stow.exe" "$PLUGINSDIR\old-stow-uninstaller.exe"
    ExecWait '"$PLUGINSDIR\old-stow-uninstaller.exe" ${MODE} /S --updated _?=$R8'
    Delete "$R8\Uninstall Stow.exe"
    RMDir "$R8"
  ${EndIf}
!macroend

!macro NSIS_HOOK_PREINSTALL
  Push $R8
  Push $R9
  !insertmacro STOW_REMOVE_OLD HKCU "/currentuser"
  !insertmacro STOW_REMOVE_OLD HKLM "/allusers"
  Pop $R9
  Pop $R8
!macroend
