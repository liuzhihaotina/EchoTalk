#!/bin/bash

echo "=== Checking Memory Module Files ==="
echo ""

files=(
  "app/src/main/java/com/echotalk/memory/VocabularyItem.kt"
  "app/src/main/java/com/echotalk/memory/VocabularyManager.kt"
  "app/src/main/java/com/echotalk/memory/ForgettingCurve.kt"
  "app/src/main/java/com/echotalk/ui/VocabularyScreen.kt"
  "app/src/main/java/com/echotalk/ui/VocabularyReviewScreen.kt"
  "app/src/main/java/com/echotalk/ui/VocabularyNavigator.kt"
)

for file in "${files[@]}"; do
  if [ -f "$file" ]; then
    lines=$(wc -l < "$file")
    echo "✓ $file ($lines lines)"
  else
    echo "✗ $file (missing)"
  fi
done

echo ""
echo "=== Checking Integration ==="
echo ""

# Check ChatViewModel includes VocabularyManager
if grep -q "VocabularyManager" app/src/main/java/com/echotalk/ui/ChatViewModel.kt; then
  echo "✓ ChatViewModel imports VocabularyManager"
else
  echo "✗ ChatViewModel missing VocabularyManager import"
fi

# Check Settings includes vocabulary options
if grep -q "vocabularyEnabled" app/src/main/java/com/echotalk/data/Settings.kt; then
  echo "✓ Settings includes vocabulary options"
else
  echo "✗ Settings missing vocabulary options"
fi

# Check ChatScreen includes vocabulary button
if grep -q "showVocabulary" app/src/main/java/com/echotalk/ui/ChatScreen.kt; then
  echo "✓ ChatScreen includes vocabulary UI"
else
  echo "✗ ChatScreen missing vocabulary UI"
fi

# Check SettingsScreen includes vocabulary settings
if grep -q "Vocabulary Learning" app/src/main/java/com/echotalk/ui/SettingsScreen.kt; then
  echo "✓ SettingsScreen includes vocabulary settings"
else
  echo "✗ SettingsScreen missing vocabulary settings"
fi

echo ""
echo "=== Storage Location Info ==="
echo ""
echo "Vocabulary data will be stored in:"
echo "  {externalCacheDir}/vocabulary/"
echo ""
echo "Typical path on Android device:"
echo "  /storage/emulated/0/Android/data/com.echotalk/cache/vocabulary/"

