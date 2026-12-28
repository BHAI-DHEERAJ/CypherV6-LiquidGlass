# New Modules Created

## 1. FreezeEnhanced (Combat)

**Location:** `src/main/java/keystrokesmod/module/impl/combat/FreezeEnhanced.java`

**Size:** 700 lines

**Features:**
- Freezes target packets on hit (like Backtrack)
- Shows real position with animated visuals
- Sends burst of attacks after freeze ends
- Animated curved boxes with glow effects
- Animated scan effect around frozen target
- Animated dashed connector line
- Configurable freeze duration and burst settings
- Visual indicators with progress bars

**Settings:**
- Freeze Duration (250-10000ms)
- Burst Attacks (1-30)
- Burst Spread (100-1000ms)
- Extra Per Re-hit (0-10)
- Trigger Range (2-12 blocks)
- Max Distance (3-12 blocks)
- Burst Range (2-8 blocks)
- Players only toggle
- Frozen box toggle
- Real position box toggle
- Connector toggle
- Trail toggle
- Indicator toggle
- Scan effect toggle
- Pulse effect toggle
- Animation speed (0.1-3.0x)

## 2. LegitScaffold (Legit)

**Location:** `src/main/java/keystrokesmod/module/impl/legit/LegitScaffold.java`

**Size:** 321 lines

**Features:**
- Sneak-based scaffold (like "1----1" pattern)
- Places blocks while sneaking at edges
- Natural-looking downward rotations
- Auto-swap to blocks
- Safe walk to prevent falling
- Block count display
- Configurable sneak timing

**Settings:**
- Sneak every (1-10 blocks)
- Sneak time (50-400ms)
- Rotate down toggle
- Pitch amount (60-90 degrees)
- Auto swap toggle
- Swing arm toggle
- Safe walk toggle
- Show block count toggle
- Min rotation speed (5-50%)
- Max rotation speed (5-50%)

## Module Counts Updated

- **Total modules:** 119 (was 117)
- **Combat modules:** 19 (was 17)
- **Legit modules:** 2 (was 1)

## Files Modified

1. `src/main/java/keystrokesmod/module/impl/combat/FreezeEnhanced.java` - NEW
2. `src/main/java/keystrokesmod/module/impl/legit/LegitScaffold.java` - NEW
3. `src/main/java/keystrokesmod/module/ModuleManager.java` - Registered both modules
4. `README.md` - Updated module counts and lists

## CI/CD

The GitHub Actions workflow (`.github/workflows/gradle.yml`) is already configured to:
- Trigger on push with **.java file changes
- Build with JDK 8 (Temurin)
- Validate Gradle wrapper
- Execute build with error annotations
- Send JAR to Discord webhook (if configured)
- Upload build artifacts

The CI will automatically build when you push these changes.
