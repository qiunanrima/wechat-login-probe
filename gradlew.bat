@echo off
setlocal
set "APP_HOME=%~dp0"
set "GRADLE_USER_HOME=%APP_HOME%.gradle-user-home"
set "TEMP=%APP_HOME%scratch\temp"
set "TMP=%TEMP%"
if not exist "%TEMP%" mkdir "%TEMP%"
if defined JAVA_HOME (
    set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
) else (
    set "JAVA_EXE=java.exe"
)
"%JAVA_EXE%" "-Djava.io.tmpdir=%TEMP%" -classpath "%APP_HOME%gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
exit /b %ERRORLEVEL%
