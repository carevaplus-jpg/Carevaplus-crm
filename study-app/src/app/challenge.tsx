import { LinearGradient } from 'expo-linear-gradient';
import { router } from 'expo-router';
import { useEffect, useMemo, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import Animated, { Easing, FadeIn, FadeInDown, useAnimatedStyle, useSharedValue, withRepeat, withTiming, ZoomIn } from 'react-native-reanimated';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { buildChallenge, CHALLENGE_SECONDS, CHALLENGE_SIZE } from '@/lib/challenge';
import { dayKey } from '@/lib/dates';
import { XP } from '@/lib/progress';
import { useStore } from '@/store';
import { live, useMySubjects } from '@/store/selectors';
import { colors, fonts, space } from '@/theme/tokens';
import { Aurora, Button, Confetti, CountUp, Empty, IconButton, Icon, QuestionRunner, Ring, T, type RunnerQuestion, type RunnerResult } from '@/ui';

function Orb() {
  const t = useSharedValue(0);
  useEffect(() => {
    t.set(withRepeat(withTiming(1, { duration: 6000, easing: Easing.linear }), -1, false));
  }, [t]);
  const spin = useAnimatedStyle(() => ({ transform: [{ rotate: `${t.value * 360}deg` }, { scale: 1 + Math.sin(t.value * Math.PI * 4) * 0.04 }] }));
  return (
    <View style={styles.orbWrap}>
      <Animated.View style={[styles.orbHalo, spin]}>
        <LinearGradient colors={['#FFB84D', '#FF6B95', '#8B6CFF', '#3FE0B8']} start={{ x: 0, y: 0 }} end={{ x: 1, y: 1 }} style={StyleSheet.absoluteFill} />
      </Animated.View>
      <View style={styles.orbCore}>
        <Icon name="flash" size={46} color="#FFD27A" />
      </View>
    </View>
  );
}

export default function Challenge() {
  const insets = useSafeAreaInsets();
  const subjects = useMySubjects();
  const progress = useStore((s) => s.data.progress);
  const done = useStore((s) => s.data.challenges[dayKey()]);
  const challenges = useStore((s) => s.data.challenges);
  const finishChallenge = useStore((s) => s.finishChallenge);
  const trackAnswers = useStore((s) => s.trackAnswers);
  const [mode, setMode] = useState<'intro' | 'run' | 'done'>('intro');
  const [practice, setPractice] = useState(false);
  const [questions, setQuestions] = useState<RunnerQuestion[]>([]);
  const [result, setResult] = useState<{ correct: number; total: number; seconds: number } | null>(null);
  const [burst, setBurst] = useState(0);
  const doneToday = !!done && !done.deleted;
  const available = useMemo(() => buildChallenge(subjects, progress).length, [subjects, progress]);
  const count = live(challenges).length;

  const start = (asPractice: boolean) => {
    setPractice(asPractice);
    setQuestions(buildChallenge(subjects, progress, asPractice));
    setMode('run');
  };

  const finish = (results: RunnerResult[], seconds: number) => {
    const correct = results.filter((r) => r.correct).length;
    trackAnswers(results.map((r) => ({ question: r.question, subjectId: r.subjectId, correct: r.correct })));
    finishChallenge({ total: results.length, correct, seconds });
    setResult({ correct, total: results.length, seconds });
    setMode('done');
    if (correct >= Math.ceil(results.length / 2)) setBurst(Date.now());
  };

  return (
    <View style={{ flex: 1, backgroundColor: colors.bg }}>
      <Aurora palette={['#FF8A3D', '#8B6CFF', '#FF6B95']} intensity={0.8} />
      <View style={[styles.wrap, { paddingTop: insets.top + space.sm, paddingBottom: insets.bottom + space.lg }]}>
        <View style={styles.top}>
          <IconButton icon="close" label="Close" onPress={() => router.back()} />
          <T variant="h3">{practice ? 'Practice round' : 'Daily challenge'}</T>
          <View style={{ width: 40 }} />
        </View>

        {mode === 'intro' && (
          available === 0 ? (
            <Empty icon="flash-outline" title="No questions yet" body="Your subjects don't have quiz questions yet. Add flashcards and try a chapter quiz instead." />
          ) : (
            <View style={styles.center}>
              <Animated.View entering={ZoomIn.springify().damping(12)}>
                <Orb />
              </Animated.View>
              <Animated.View entering={FadeInDown.delay(150).springify()} style={{ alignItems: 'center', gap: space.sm }}>
                <T variant="hero" center>{doneToday ? 'Done for today!' : "Today's 5"}</T>
                <T variant="body" color={colors.textDim} center>
                  {doneToday
                    ? `You scored ${done.correct}/${done.total} today. A new challenge opens at midnight.`
                    : `${CHALLENGE_SIZE} questions from your own chapters, ${CHALLENGE_SECONDS} seconds each. Finish for a +${XP.challenge} XP bonus.`}
                </T>
                <View style={styles.badge}>
                  <Icon name="trophy-outline" size={14} color={colors.amber} />
                  <T variant="small" color={colors.amber}>{count} challenge{count === 1 ? '' : 's'} finished</T>
                </View>
              </Animated.View>
              <Animated.View entering={FadeInDown.delay(300).springify()} style={{ alignSelf: 'stretch', gap: space.sm }}>
                {doneToday ? (
                  <Button label="Practice round (no bonus)" icon="refresh" onPress={() => start(true)} size="lg" />
                ) : (
                  <Button label="Start the challenge" icon="flash" onPress={() => start(false)} size="lg" />
                )}
              </Animated.View>
            </View>
          )
        )}

        {mode === 'run' && <QuestionRunner questions={questions} seconds={CHALLENGE_SECONDS} onFinish={finish} />}

        {mode === 'done' && result && (
          <View style={styles.center}>
            <Animated.View entering={ZoomIn.springify().damping(11)}>
              <Ring size={170} stroke={14} progress={result.correct / Math.max(1, result.total)} color="#FFB84D" color2="#FF6B95">
                <CountUp value={result.correct} style={{ fontFamily: fonts.display, fontSize: 48, lineHeight: 54, color: colors.text }} />
                <T variant="small" color={colors.textDim}>of {result.total}</T>
              </Ring>
            </Animated.View>
            <Animated.View entering={FadeIn.delay(400)} style={{ alignItems: 'center', gap: space.sm }}>
              <T variant="h1" center>
                {result.correct === result.total ? 'Flawless! 🏆' : result.correct >= result.total * 0.6 ? 'Brilliant work!' : 'Good effort. Keep going!'}
              </T>
              <T variant="body" color={colors.textDim} center>
                {result.correct < result.total ? 'The ones you missed are waiting in your Mistake book.' : 'Every answer right, in ' + result.seconds + ' seconds.'}
              </T>
            </Animated.View>
            <View style={{ alignSelf: 'stretch', gap: space.sm }}>
              {result.correct < result.total && <Button label="Open Mistake book" icon="construct-outline" variant="secondary" onPress={() => router.replace('/mistakes')} />}
              <Button label="Done" icon="checkmark" onPress={() => router.back()} size="lg" />
            </View>
          </View>
        )}
      </View>
      <Confetti fire={burst} />
    </View>
  );
}

const styles = StyleSheet.create({
  wrap: { flex: 1, paddingHorizontal: space.xl, gap: space.lg, width: '100%', maxWidth: 720, alignSelf: 'center' },
  top: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  center: { flex: 1, alignItems: 'center', justifyContent: 'center', gap: space.xxl },
  orbWrap: { width: 150, height: 150, alignItems: 'center', justifyContent: 'center' },
  orbHalo: { position: 'absolute', width: 150, height: 150, borderRadius: 75, overflow: 'hidden', opacity: 0.85 },
  orbCore: { width: 124, height: 124, borderRadius: 62, backgroundColor: '#0C0C18', alignItems: 'center', justifyContent: 'center' },
  badge: { flexDirection: 'row', alignItems: 'center', gap: 6, paddingHorizontal: 12, paddingVertical: 6, borderRadius: 999, backgroundColor: 'rgba(255,184,77,0.12)', marginTop: space.xs },
});
