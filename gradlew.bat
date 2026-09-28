@echo off
setlocal
set "ALERTA_JAVA=java.exe"
if defined JAVA_HOME set "ALERTA_JAVA=%JAVA_HOME%\bin\java.exe"
"%ALERTA_JAVA%" -Xmx256m -classpath "%~dp0gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
exit /b %ERRORLEVEL%
