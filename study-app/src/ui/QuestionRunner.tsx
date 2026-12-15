import { useEffect, useRef, useState } from 'react';
import { ScrollView, StyleSheet, View } from 'react-native';
import Animated, {
  Easing,
  FadeIn,
  FadeInDown,
  FadeInRight,
  useAnimatedStyle,
  useSharedValue,
  withSequence,
  withSpring,
  withTiming,
  ZoomIn,
} from 'react-native-reanimated';

import type { QuizQuestion } from '@/data/content';
import { colors, fonts, motion, radius, space } from '@/theme/tokens';

import { Button } from './Button';
import { haptic } from './haptics';
import { Icon } from './Icon';
import { Pulse } from './Pulse';
import { Tap } from './Pressable';
import { T } from './Text';

export interface RunnerQuestion {
  question: QuizQuestion;
  subjectId: string;
  label?: string; // e.g. "Science · Ch 4"
  color?: string;
}

export interface RunnerResult {
  question: QuizQuestion;
  subjectId: string;
  picked: number | null; // null = time ran out
  correct: boolean;
}

function Option({ text, state, index, onPress }: { text: string; state: 'idle' | 'right' | 'wrong' | 'dim'; index: number; onPress: () => void }) {
  const x = useSharedValue(0);
  const pop = useSharedValue(1);
  useEffect(() => {
    if (state === 'wrong') x.set(withSequence(withTiming(-9, { duration: 50 }), withTiming(9, { duration: 70 }), withTiming(-6, { duration: 60 }), withTiming(0, { duration: 60 })));
    if (state === 'right') pop.set(withSequence(withSpring(1.02, motion.bouncy), withSpring(1, motion.snappy)));
  }, [state, x, pop]);
  const a = useAnimatedStyle(() => ({ transform: [{ translateX: x.value }, { scale: pop.value }] }));
  const border = state === 'right' ? colors.success : state === 'wrong' ? colors.danger : colors.border;
  const bg = state === 'right' ? 'rgba(63,224,160,0.14)' : state === 'wrong' ? 'rgba(255,93,108,0.12)' : colors.surface;
  return (
    <Animated.View entering={FadeInDown.delay(120 + index * 70).springify().damping(16)} style={a}>
      <Tap onPress={onPress} feedback="none" style={[styles.option, { borderColor: border, backgroundColor: bg, opacity: state === 'dim' ? 0.45 : 1 }]}>
        <View style={[styles.letter, state === 'right' && { backgroundColor: colors.success }, state === 'wrong' && { backgroundColor: colors.danger }]}>
          {state === 'right' ? (
            <Animated.View entering={ZoomIn.springify()}><Icon name="checkmark" size={16} color="#06110D" /></Animated.View>
          ) : state === 'wrong' ? (
            <Animated.View entering={ZoomIn.springify()}><Icon name="close" size={16} color="#fff" /></Animated.View>
          ) : (
            <T variant="bodyStrong" color={colors.textDim}>{String.fromCharCode(65 + index)}</T>
          )}
        </View>
        <T variant="bodyStrong" style={{ flex: 1 }}>{text}</T>
      </Tap>
    </Animated.View>
  );
}

function TimerBar({ seconds, running, onTimeout, resetKey }: { seconds: number; running: boolean; onTimeout: () => void; resetKey: number }) {
  const p = useSharedValue(1);
  const done = useRef(onTimeout);
  useEffect(() => {
    done.current = onTimeout;
  }, [onTimeout]);
  useEffect(() => {
    if (!running) {
      p.set(p.get()); // freeze where it stopped
      return;
    }
    p.set(1);
    p.set(withTiming(0, { duration: seconds * 1000, easing: Easing.linear }));
    const t = setTimeout(() => done.current(), seconds * 1000);
    return () => clearTimeout(t);
  }, [resetKey, running, seconds, p]);
  const a = useAnimatedStyle(() => ({
    width: `${p.value * 100}%`,
    backgroundColor: p.value > 0.5 ? colors.mint : p.value > 0.2 ? colors.amber : colors.danger,
  }));
  return (
    <View style={styles.timerTrack}>
      <Animated.View style={[styles.timerFill, a]} />
    </View>
  );
}

/** Runs a set of multiple-choice questions with animated feedback, combos and an optional timer. */
export function QuestionRunner({ questions, seconds, onFinish }: { questions: RunnerQuestion[]; seconds?: number; onFinish: (results: RunnerResult[], secondsTaken: number) => void }) {
  const [i, setI] = useState(0);
  const [picked, setPicked] = useState<number | null | undefined>(undefined); // undefined = not answered yet
  const [results, setResults] = useState<RunnerResult[]>([]);
  const [combo, setCombo] = useState(0);
  const started = useRef(0);
  useEffect(() => {
    started.current = Date.now();
  }, []);
  const cur = questions[i];
  const answered = picked !== undefined;

  const answer = (k: number | null) => {
    if (answered || !cur) return;
    const ok = k === cur.question.answer;
    setPicked(k);
    setCombo((c) => (ok ? c + 1 : 0));
    if (ok) haptic.success();
    else haptic.warn();
  };

  const next = () => {
    if (!cur || !answered) return;
    const r: RunnerResult = { question: cur.question, subjectId: cur.subjectId, picked: picked ?? null, correct: picked === cur.question.answer };
    const all = [...results, r];
    setResults(all);
    setPicked(undefined);
    if (i + 1 >= questions.length) onFinish(all, Math.round((Date.now() - started.current) / 1000));
    else setI(i + 1);
  };

  if (!cur) return null;
  const accent = cur.color ?? colors.primary;
  return (
    <View style={{ flex: 1, gap: space.lg }}>
      <View style={styles.dots}>
        {questions.map((_, k) => {
          const r = results[k];
          const c = r ? (r.correct ? colors.success : colors.danger) : k === i ? accent : 'rgba(255,255,255,0.12)';
          return <View key={k} style={[styles.dot, { backgroundColor: c, flex: k === i ? 2 : 1 }]} />;
        })}
      </View>
      {seconds ? <TimerBar seconds={seconds} running={!answered} onTimeout={() => answer(null)} resetKey={i} /> : null}

      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xl }} showsVerticalScrollIndicator={false}>
        <Animated.View key={`q-${i}`} entering={FadeInRight.springify().damping(17)} style={{ gap: space.sm }}>
          <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' }}>
            <T variant="micro" color={accent}>{cur.label ?? `Question ${i + 1}`} · {i + 1}/{questions.length}</T>
            {combo >= 2 && (
              <Pulse>
                <View style={styles.combo}>
                  <Icon name="flame" size={14} color={colors.amber} />
                  <T variant="small" color={colors.amber}>{combo} in a row</T>
                </View>
              </Pulse>
            )}
          </View>
          <T style={{ fontFamily: fonts.displaySemi, fontSize: 21, lineHeight: 29, color: colors.text }}>{cur.question.q}</T>
        </Animated.View>

        <View key={`o-${i}`} style={{ gap: space.sm }}>
          {cur.question.options.map((o, k) => {
            const state: 'idle' | 'right' | 'wrong' | 'dim' = !answered
              ? 'idle'
              : k === cur.question.answer
                ? 'right'
                : k === picked
                  ? 'wrong'
                  : 'dim';
            return <Option key={k} text={o} index={k} state={state} onPress={() => answer(k)} />;
          })}
        </View>

        {answered && (
          <Animated.View entering={FadeIn.duration(250)} style={[styles.explain, { borderColor: picked === cur.question.answer ? 'rgba(63,224,160,0.35)' : 'rgba(255,93,108,0.35)' }]}>
            <T variant="bodyStrong" color={picked === cur.question.answer ? colors.success : picked === null ? colors.amber : colors.danger}>
              {picked === cur.question.answer ? 'Correct!' : picked === null ? "Time's up" : 'Not quite'}
            </T>
            <T variant="small" color={colors.textDim}>{cur.question.explain}</T>
          </Animated.View>
        )}
      </ScrollView>

      <Button label={i + 1 >= questions.length ? 'See results' : 'Next'} iconRight="arrow-forward" onPress={next} disabled={!answered} size="lg" />
    </View>
  );
}

const styles = StyleSheet.create({
  dots: { flexDirection: 'row', gap: 5 },
  dot: { height: 6, borderRadius: 3 },
  timerTrack: { height: 4, borderRadius: 2, backgroundColor: 'rgba(255,255,255,0.08)', overflow: 'hidden' },
  timerFill: { height: '100%', borderRadius: 2 },
  option: { flexDirection: 'row', alignItems: 'center', gap: space.md, padding: space.md, borderRadius: radius.md, borderWidth: 1.5 },
  letter: { width: 32, height: 32, borderRadius: 10, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.surfaceStrong },
  combo: { flexDirection: 'row', alignItems: 'center', gap: 4, paddingHorizontal: 10, paddingVertical: 4, borderRadius: radius.pill, backgroundColor: 'rgba(255,184,77,0.14)' },
  explain: { gap: 4, padding: space.md, borderRadius: radius.md, borderWidth: 1, backgroundColor: colors.surface },
});
