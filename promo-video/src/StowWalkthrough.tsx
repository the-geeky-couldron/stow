import React from 'react';
import {AbsoluteFill, Easing, interpolate, useCurrentFrame, useVideoConfig} from 'remotion';
import {TransitionSeries, linearTiming} from '@remotion/transitions';
import {fade} from '@remotion/transitions/fade';
import {COLORS, FONTS, PhoneFrame, StowLogoMark} from './tokens';

const OpeningScene: React.FC = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();

  const chips = ['USB-C OTG Drives', 'microSD Cards', 'MacBook · Windows · Linux', 'SHA-256 Verified'];

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.linenBg,
        fontFamily: FONTS.sans,
        padding: '76px 92px',
        display: 'flex',
        flexDirection: 'column',
        justifyContent: 'center',
        alignItems: 'flex-start',
        gap: 28,
      }}
    >
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          gap: 20,
          opacity: interpolate(frame, [0, 0.45 * fps], [0, 1], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
          scale: interpolate(frame, [0, 0.55 * fps], [0.85, 1], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
            easing: Easing.spring({damping: 200}),
          }),
        }}
      >
        <StowLogoMark size={76} />
        <div
          style={{
            fontSize: 54,
            fontWeight: 800,
            color: COLORS.pinePrimary,
            letterSpacing: '-0.03em',
          }}
        >
          Stow
        </div>
      </div>

      <div
        style={{
          fontSize: 74,
          fontWeight: 800,
          lineHeight: 1.06,
          letterSpacing: '-0.035em',
          color: COLORS.ink,
          maxWidth: 980,
          opacity: interpolate(frame, [0.18 * fps, 0.7 * fps], [0, 1], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
          translate: `0px ${interpolate(frame, [0.18 * fps, 0.7 * fps], [28, 0], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          })}px`,
        }}
      >
        Own every byte of your Android phone.
      </div>

      <div
        style={{
          fontSize: 30,
          fontWeight: 400,
          color: COLORS.inkMuted,
          maxWidth: 880,
          lineHeight: 1.38,
          opacity: interpolate(frame, [0.38 * fps, 0.9 * fps], [0, 1], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
          }),
        }}
      >
        Offline whole-phone backup &amp; restore — zero cloud, zero phone temp space, resumable over USB-C.
      </div>

      <div
        style={{
          display: 'flex',
          gap: 14,
          flexWrap: 'wrap',
          marginTop: 8,
          opacity: interpolate(frame, [0.55 * fps, 1.05 * fps], [0, 1], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
          }),
          translate: `0px ${interpolate(frame, [0.55 * fps, 1.05 * fps], [18, 0], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          })}px`,
        }}
      >
        {chips.map((c, idx) => (
          <div
            key={c}
            style={{
              padding: '12px 22px',
              borderRadius: 999,
              backgroundColor: idx === 3 ? COLORS.pinePrimary : COLORS.linenLowest,
              color: idx === 3 ? COLORS.heroInk : COLORS.ink,
              border: idx === 3 ? 'none' : `1.5px solid ${COLORS.hairline}`,
              fontSize: 20,
              fontWeight: 600,
            }}
          >
            {c}
          </div>
        ))}
      </div>
    </AbsoluteFill>
  );
};

const ScreensScene: React.FC = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();

  const items = [
    'Photos, Videos & Original Timestamps',
    'Documents, Downloads & Custom Folders',
    'Contacts (.vcf), Call Logs, Calendar & SMS',
    'Play Store Split APKs via PackageInstaller',
  ];

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.pinePrimary,
        fontFamily: FONTS.sans,
        padding: '54px 72px',
        display: 'flex',
        flexDirection: 'row',
        alignItems: 'center',
        justifyContent: 'space-between',
        gap: 48,
      }}
    >
      <div
        style={{
          flex: 1,
          display: 'flex',
          flexDirection: 'column',
          gap: 22,
          opacity: interpolate(frame, [0, 0.55 * fps], [0, 1], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
          }),
          translate: `${interpolate(frame, [0, 0.65 * fps], [-32, 0], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          })}px 0px`,
        }}
      >
        <div
          style={{
            fontSize: 56,
            fontWeight: 800,
            color: COLORS.heroInk,
            lineHeight: 1.08,
            letterSpacing: '-0.03em',
          }}
        >
          Every file &amp; record, accounted for.
        </div>
        <div style={{fontSize: 24, color: COLORS.heroMuted, lineHeight: 1.42}}>
          Material Design 3 in cotton-linen light and basalt dark — with adaptive tablet support.
        </div>
        <div style={{display: 'flex', flexDirection: 'column', gap: 14, marginTop: 6}}>
          {items.map((text, idx) => (
            <div
              key={text}
              style={{
                display: 'flex',
                alignItems: 'center',
                gap: 14,
                opacity: interpolate(frame, [(0.3 + idx * 0.14) * fps, (0.7 + idx * 0.14) * fps], [0, 1], {
                  extrapolateLeft: 'clamp',
                  extrapolateRight: 'clamp',
                }),
              }}
            >
              <div
                style={{
                  width: 12,
                  height: 12,
                  borderRadius: 999,
                  backgroundColor: idx === 1 ? COLORS.stripDocs : COLORS.stripPhotos,
                  flexShrink: 0,
                }}
              />
              <div style={{fontSize: 22, fontWeight: 500, color: COLORS.heroInk}}>{text}</div>
            </div>
          ))}
        </div>
      </div>

      <div style={{display: 'flex', gap: 22, alignItems: 'center'}}>
        <PhoneFrame
          screenshot="phone.png"
          width={248}
          style={{
            translate: `0px ${interpolate(frame, [0.1 * fps, 0.85 * fps], [44, -10], {
              extrapolateLeft: 'clamp',
              extrapolateRight: 'clamp',
              easing: Easing.bezier(0.16, 1, 0.3, 1),
            })}px`,
          }}
        />
        <PhoneFrame
          screenshot="phone-dark.png"
          width={248}
          darkBorder
          style={{
            translate: `0px ${interpolate(frame, [0.22 * fps, 0.95 * fps], [68, 16], {
              extrapolateLeft: 'clamp',
              extrapolateRight: 'clamp',
              easing: Easing.bezier(0.16, 1, 0.3, 1),
            })}px`,
          }}
        />
      </div>
    </AbsoluteFill>
  );
};

const PipelineScene: React.FC = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();

  const progressPct = Math.round(
    interpolate(frame, [0.25 * fps, 2.35 * fps], [0, 100], {
      extrapolateLeft: 'clamp',
      extrapolateRight: 'clamp',
      easing: Easing.bezier(0.22, 1, 0.36, 1),
    })
  );
  const doneGb = ((34.77 * progressPct) / 100).toFixed(2);
  const verifiedOpacity = interpolate(frame, [2.25 * fps, 2.65 * fps], [0, 1], {
    extrapolateLeft: 'clamp',
    extrapolateRight: 'clamp',
  });

  const nodes = [
    {title: 'Android Phone', sub: '0 MB temp space', accent: COLORS.patina},
    {title: '64 KB RAM Stream', sub: 'DEFLATE docs · Fast media', accent: COLORS.ochreDark},
    {title: 'USB-C / SD / Laptop', sub: '1x destination size', accent: COLORS.stripPhotos},
  ];

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.basaltBg,
        fontFamily: FONTS.sans,
        padding: '64px 82px',
        display: 'flex',
        flexDirection: 'column',
        justifyContent: 'space-between',
      }}
    >
      <div>
        <div
          style={{
            fontSize: 58,
            fontWeight: 800,
            color: COLORS.basaltInk,
            letterSpacing: '-0.03em',
            lineHeight: 1.08,
          }}
        >
          Zero phone staging. Resumable at any byte.
        </div>
        <div style={{fontSize: 25, color: COLORS.basaltMuted, marginTop: 12}}>
          Streams straight to your drive or laptop—even on a 99%-full phone. Unplugged mid-transfer? Resume right where it stopped.
        </div>
      </div>

      {/* 3-node streaming architecture */}
      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 18}}>
        {nodes.map((node, i) => (
          <React.Fragment key={node.title}>
            <div
              style={{
                flex: 1,
                backgroundColor: COLORS.basaltSurface,
                border: `1.5px solid ${COLORS.basaltHairline}`,
                borderRadius: 20,
                padding: '24px 24px',
                opacity: interpolate(frame, [i * 0.16 * fps, (0.45 + i * 0.16) * fps], [0, 1], {
                  extrapolateLeft: 'clamp',
                  extrapolateRight: 'clamp',
                }),
              }}
            >
              <div style={{width: 36, height: 5, borderRadius: 99, backgroundColor: node.accent, marginBottom: 14}} />
              <div style={{fontSize: 24, fontWeight: 700, color: COLORS.basaltInk}}>{node.title}</div>
              <div style={{fontSize: 18, fontFamily: FONTS.mono, color: COLORS.basaltMuted, marginTop: 6}}>{node.sub}</div>
            </div>
            {i < nodes.length - 1 ? (
              <div style={{fontSize: 30, fontFamily: FONTS.mono, color: COLORS.patina, fontWeight: 700}}>→</div>
            ) : null}
          </React.Fragment>
        ))}
      </div>

      {/* Live telemetry bar */}
      <div
        style={{
          backgroundColor: COLORS.basaltSurface,
          border: `1.5px solid ${COLORS.patina}`,
          borderRadius: 22,
          padding: '24px 28px',
          display: 'flex',
          flexDirection: 'column',
          gap: 14,
        }}
      >
        <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'baseline'}}>
          <div style={{fontSize: 22, fontWeight: 700, color: COLORS.basaltInk}}>
            USB-C Direct Resumable Transfer · Nothing A142 → MacBook Pro
          </div>
          <div style={{fontSize: 38, fontWeight: 800, fontFamily: FONTS.mono, color: COLORS.patina}}>
            {progressPct}%
          </div>
        </div>
        <div style={{height: 14, borderRadius: 999, backgroundColor: COLORS.basaltContainer, overflow: 'hidden'}}>
          <div
            style={{
              height: '100%',
              width: `${progressPct}%`,
              backgroundColor: COLORS.patina,
              borderRadius: 999,
            }}
          />
        </div>
        <div
          style={{
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            fontFamily: FONTS.mono,
            fontSize: 20,
            color: COLORS.basaltMuted,
          }}
        >
          <span>{doneGb} GB / 34.77 GB · 2,047 files · 21.5 MB/s</span>
          <span
            style={{
              backgroundColor: COLORS.heroDark,
              color: COLORS.patina,
              padding: '6px 14px',
              borderRadius: 999,
              fontSize: 16,
              fontWeight: 700,
              opacity: verifiedOpacity,
            }}
          >
            SHA-256 VERIFIED ✓
          </span>
        </div>
      </div>
    </AbsoluteFill>
  );
};

const EcosystemOutroScene: React.FC = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.linenBg,
        fontFamily: FONTS.sans,
        padding: '56px 76px',
        display: 'flex',
        flexDirection: 'row',
        alignItems: 'center',
        justifyContent: 'space-between',
        gap: 54,
      }}
    >
      <PhoneFrame
        screenshot="phone-targets-bottom.png"
        width={254}
        style={{
          translate: `0px ${interpolate(frame, [0, 0.7 * fps], [36, 0], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          })}px`,
        }}
      />

      <div
        style={{
          flex: 1,
          display: 'flex',
          flexDirection: 'column',
          gap: 22,
          opacity: interpolate(frame, [0.1 * fps, 0.65 * fps], [0, 1], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
          }),
        }}
      >
        <div style={{display: 'flex', alignItems: 'center', gap: 16}}>
          <StowLogoMark size={60} />
          <div style={{fontSize: 42, fontWeight: 800, color: COLORS.pinePrimary, letterSpacing: '-0.025em'}}>
            Stow v1.1.1
          </div>
        </div>

        <div
          style={{
            fontSize: 56,
            fontWeight: 800,
            color: COLORS.ink,
            lineHeight: 1.08,
            letterSpacing: '-0.03em',
          }}
        >
          Private. Offline. Verifiable.
        </div>

        <div style={{fontSize: 24, color: COLORS.inkMuted, lineHeight: 1.42}}>
          Signed Android APK + native desktop apps for macOS, Windows, and Linux — with automatic GitHub Releases in-app updates.
        </div>

        <div style={{display: 'flex', gap: 12, flexWrap: 'wrap', marginTop: 4}}>
          {['Android APK', 'macOS .dmg', 'Windows .exe', 'Linux AppImage / .deb'].map((pill) => (
            <div
              key={pill}
              style={{
                backgroundColor: COLORS.pineContainer,
                color: COLORS.pineOnContainer,
                padding: '10px 18px',
                borderRadius: 999,
                fontSize: 19,
                fontWeight: 700,
              }}
            >
              {pill}
            </div>
          ))}
        </div>

        <div
          style={{
            marginTop: 10,
            fontFamily: FONTS.mono,
            fontSize: 21,
            color: COLORS.pinePrimary,
            fontWeight: 600,
          }}
        >
          github.com/the-geeky-couldron/stow
        </div>
      </div>
    </AbsoluteFill>
  );
};

export const StowWalkthrough: React.FC = () => {
  const {fps} = useVideoConfig();
  const transitionFrames = Math.round(0.5 * fps);

  return (
    <TransitionSeries>
      <TransitionSeries.Sequence name="Opening" durationInFrames={Math.round(2.5 * fps)}>
        <OpeningScene />
      </TransitionSeries.Sequence>
      <TransitionSeries.Transition
        presentation={fade()}
        timing={linearTiming({durationInFrames: transitionFrames})}
      />
      <TransitionSeries.Sequence name="Android Screens" durationInFrames={Math.round(3.2 * fps)}>
        <ScreensScene />
      </TransitionSeries.Sequence>
      <TransitionSeries.Transition
        presentation={fade()}
        timing={linearTiming({durationInFrames: transitionFrames})}
      />
      <TransitionSeries.Sequence name="Zero-Staging Engine" durationInFrames={Math.round(3.2 * fps)}>
        <PipelineScene />
      </TransitionSeries.Sequence>
      <TransitionSeries.Transition
        presentation={fade()}
        timing={linearTiming({durationInFrames: transitionFrames})}
      />
      <TransitionSeries.Sequence name="Ecosystem Outro" durationInFrames={Math.round(3.1 * fps)}>
        <EcosystemOutroScene />
      </TransitionSeries.Sequence>
    </TransitionSeries>
  );
};
