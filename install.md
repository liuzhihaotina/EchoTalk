# 1. 关闭旧终端，重新打开 PowerShell

cd D:\_tina\learning\AI_project\EchoTalk

# 2. 检查环境
java -version
adb version
.\gradlew.bat --version

# 3. 手机连接电脑、打开 USB 调试
adb devices

# 4. 手机识别成功后直接安装
.\gradlew.bat installDebug