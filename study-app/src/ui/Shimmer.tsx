import { LinearGradient } from 'expo-linear-gradient';
import { useEffect, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import Animated, { Easing, useAnimatedStyle, useSharedValue, withDelay, withRepeat, withTiming } from 'react-native-reanimated';

/** A soft band of light that sweeps across its parent every few seconds. Parent needs overflow hidden. */
export function Shimmer({ every = 4200, color = 'rgba(255,255,255,0.10)', radius = 20 }: { every?: number; color?: string; radius?: number }) {
  const [w, setW] = useState(0);
  const t = useSharedValue(0);
  useEffect(() => {
    t.set(withRepeat(withDelay(every - 1400, withTiming(1, { duration: 1400, easing: Easing.inOut(Easing.quad) })), -1, false));
  }, [t, every]);
  const style = useAnimatedStyle(() => ({ transform: [{ translateX: -w + t.value * w * 2.2 }, { rotate: '18deg' }] }));
  return (
    <View pointerEvents="none" onLayout={(e) => setW(e.nativeEvent.layout.width)} style={[StyleSheet.absoluteFill, { borderRadius: radius, overflow: 'hidden' }]}>
      {w > 0 && (
        <Animated.View style={[{ position: 'absolute', top: -60, bottom: -60, width: w * 0.45 }, style]}>
          <LinearGradient colors={['rgba(255,255,255,0)', color, 'rgba(255,255,255,0)']} start={{ x: 0, y: 0.5 }} end={{ x: 1, y: 0.5 }} style={StyleSheet.absoluteFill} />
        </Animated.View>
      )}
    </View>
  );
}
