import { useEffect, type ReactNode } from 'react';
import Animated, { Easing, useAnimatedStyle, useSharedValue, withRepeat, withSequence, withTiming } from 'react-native-reanimated';

/** Gently breathes its child (scale + glow), e.g. a streak flame or a "new" badge. */
export function Pulse({ children, active = true, scale = 1.14, period = 1400 }: { children: ReactNode; active?: boolean; scale?: number; period?: number }) {
  const s = useSharedValue(1);
  useEffect(() => {
    if (!active) {
      s.set(withTiming(1));
      return;
    }
    s.set(withRepeat(withSequence(withTiming(scale, { duration: period / 2, easing: Easing.inOut(Easing.sin) }), withTiming(1, { duration: period / 2, easing: Easing.inOut(Easing.sin) })), -1, false));
  }, [active, s, scale, period]);
  const style = useAnimatedStyle(() => ({ transform: [{ scale: s.value }] }));
  return <Animated.View style={style}>{children}</Animated.View>;
}
