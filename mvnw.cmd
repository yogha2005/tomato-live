@echo off
setlocal

set "MAVEN_PROJECTBASEDIR=%~dp0"
if "%MAVEN_PROJECTBASEDIR:~-1%"=="\" set "MAVEN_PROJECTBASEDIR=%MAVEN_PROJECTBASEDIR:~0,-1%"

if not defined MAVEN_USER_HOME if defined USERPROFILE set "MAVEN_USER_HOME=%USERPROFILE%\.m2"

if not defined JAVA_HOME (
    set "JAVACMD=java.exe"
) else (
    set "JAVACMD=%JAVA_HOME%\bin\java.exe"
)

if not exist "%MAVEN_PROJECTBASEDIR%\.mvn\wrapper\maven-wrapper.jar" (
    echo Maven Wrapper JAR is missing: %MAVEN_PROJECTBASEDIR%\.mvn\wrapper\maven-wrapper.jar 1>&2
    exit /b 1
)

"%JAVACMD%" -classpath "%MAVEN_PROJECTBASEDIR%\.mvn\wrapper\maven-wrapper.jar" "-Dmaven.multiModuleProjectDirectory=%MAVEN_PROJECTBASEDIR%" org.apache.maven.wrapper.MavenWrapperMain %*
exit /b %ERRORLEVEL%
