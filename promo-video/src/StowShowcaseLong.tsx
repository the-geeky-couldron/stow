import React from 'react';
import {AbsoluteFill, Easing, Img, interpolate, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';
import {TransitionSeries, linearTiming} from '@remotion/transitions';
import {fade} from '@remotion/transitions/fade';
import {COLORS, FONTS, PhoneFrame, StowLogoMark} from './tokens';

const HookScene: React.FC = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();

  const subtitleOpacity = interpolate(frame, [0.1 * fps, 0.55 * fps], [0.85, 1], {
    extrapolateLeft: 'clamp',
    extrapolateRight: 'clamp',
  });
  const tagsOpacity = interpolate(frame, [0.35 * fps, 0.9 * fps], [0.6, 1], {
    extrapolateLeft: 'clamp',
    extrapolateRight: 'clamp',
  });
  const tagsY = interpolate(frame, [0.35 * fps, 0.9 * fps], [14, 0], {
    extrapolateLeft: 'clamp',
    extrapolateRight: 'clamp',
    easing: Easing.bezier(0.16, 1, 0.3, 1),
  });

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.linenBg,
        fontFamily: FONTS.sans,
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'center',
        textAlign: 'center',
        padding: '64px 88px',
        gap: 24,
      }}
    >
      <div style={{display: 'flex', alignItems: 'center', gap: 18}}>
        <StowLogoMark size={86} />
        <div style={{fontSize: 66, fontWeight: 800, color: COLORS.pinePrimary, letterSpacing: '-0.035em'}}>
          Stow
        </div>
      </div>

      <div
        style={{
          fontSize: 66,
          fontWeight: 800,
          color: COLORS.ink,
          letterSpacing: '-0.035em',
          lineHeight: 1.06,
          maxWidth: 1020,
        }}
      >
        Offline whole-phone backup for Android.
      </div>

      <div
        style={{
          fontSize: 28,
          color: COLORS.inkMuted,
          maxWidth: 880,
          lineHeight: 1.38,
          opacity: subtitleOpacity,
        }}
      >
        No cloud subscriptions. No broken macOS MTP. Zero phone temp space.
      </div>

      <div
        style={{
          display: 'flex',
          gap: 12,
          flexWrap: 'wrap',
          justifyContent: 'center',
          marginTop: 6,
          opacity: tagsOpacity,
          translate: `0px ${tagsY}px`,
        }}
      >
        {['Material Design 3', 'USB-C · microSD · Laptop', 'Split-APK Restore', '100% Open Source'].map((t, i) => (
          <div
            key={t}
            style={{
              backgroundColor: i === 0 ? COLORS.pinePrimary : COLORS.linenLowest,
              color: i === 0 ? COLORS.heroInk : COLORS.ink,
              border: i === 0 ? 'none' : `1.5px solid ${COLORS.hairline}`,
              padding: '11px 20px',
              borderRadius: 999,
              fontSize: 20,
              fontWeight: 700,
            }}
          >
            {t}
          </div>
        ))}
      </div>
    </AbsoluteFill>
  );
};

const MaterialDesignScene: React.FC = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();

  const pills = ['Cotton-Linen Light', 'Basalt Dark', 'Material You Dynamic Color', 'Adaptive Tablet Rail'];

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.linenBg,
        fontFamily: FONTS.sans,
        padding: '44px 62px',
        display: 'flex',
        flexDirection: 'column',
        justifyContent: 'space-between',
      }}
    >
      <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'flex-end', gap: 24}}>
        <div>
          <div style={{fontSize: 48, fontWeight: 800, color: COLORS.ink, letterSpacing: '-0.03em', lineHeight: 1.08}}>
            Crafted in Native Material Design 3.
          </div>
          <div style={{fontSize: 22, color: COLORS.inkMuted, marginTop: 6}}>
            Zero cloud clutter. Calm archival hierarchy across phones &amp; tablets.
          </div>
        </div>
        <div style={{display: 'flex', gap: 8, flexWrap: 'wrap', justifyContent: 'flex-end', maxWidth: 500}}>
          {pills.map((p, i) => (
            <div
              key={p}
              style={{
                backgroundColor: i === 0 ? COLORS.pinePrimary : COLORS.pineContainer,
                color: i === 0 ? COLORS.heroInk : COLORS.pineOnContainer,
                padding: '7px 14px',
                borderRadius: 999,
                fontSize: 15,
                fontWeight: 700,
                opacity: interpolate(frame, [(0.15 + i * 0.12) * fps, (0.5 + i * 0.12) * fps], [0, 1], {
                  extrapolateLeft: 'clamp',
                  extrapolateRight: 'clamp',
                }),
              }}
            >
              {p}
            </div>
          ))}
        </div>
      </div>

      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 28, marginTop: 12}}>
        <PhoneFrame
          screenshot="phone.png"
          width={220}
          style={{
            translate: `0px ${interpolate(frame, [0, 0.7 * fps], [48, 0], {
              extrapolateLeft: 'clamp',
              extrapolateRight: 'clamp',
              easing: Easing.bezier(0.16, 1, 0.3, 1),
            })}px`,
          }}
        />
        <PhoneFrame
          screenshot="phone-dark.png"
          width={220}
          darkBorder
          style={{
            translate: `0px ${interpolate(frame, [0.12 * fps, 0.85 * fps], [64, 0], {
              extrapolateLeft: 'clamp',
              extrapolateRight: 'clamp',
              easing: Easing.bezier(0.16, 1, 0.3, 1),
            })}px`,
          }}
        />
        {/* Tablet frame */}
        <div
          style={{
            width: 392,
            height: 508,
            borderRadius: 26,
            backgroundColor: '#1A201E',
            padding: 10,
            border: '1.5px solid #35403C',
            boxShadow: '0 24px 54px rgba(17, 21, 20, 0.22)',
            translate: `0px ${interpolate(frame, [0.24 * fps, 0.95 * fps], [72, 0], {
              extrapolateLeft: 'clamp',
              extrapolateRight: 'clamp',
              easing: Easing.bezier(0.16, 1, 0.3, 1),
            })}px`,
          }}
        >
          <div style={{width: '100%', height: '100%', borderRadius: 18, overflow: 'hidden'}}>
            <Img src={staticFile('screenshots/tablet.png')} style={{width: '100%', height: '100%', objectFit: 'cover'}} />
          </div>
        </div>
      </div>
    </AbsoluteFill>
  );
};

const DestinationsScene: React.FC = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();

  const targets = [
    {title: 'USB-C Flash Drives & SSDs', sub: 'Direct SAF streaming · hot-plug detection'},
    {title: 'microSD Cards', sub: 'Removable storage volume support'},
    {title: 'MacBook · Windows · Linux App', sub: 'Fast USB-C cable tunnel — zero MTP headaches'},
    {title: 'Local Wi-Fi Portal · SMB2/3 · SFTP', sub: 'QR + 6-digit PIN browser transfer or NAS push'},
  ];

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.pinePrimary,
        fontFamily: FONTS.sans,
        padding: '50px 72px',
        display: 'flex',
        flexDirection: 'row',
        alignItems: 'center',
        justifyContent: 'space-between',
        gap: 54,
      }}
    >
      <div style={{flex: 1, display: 'flex', flexDirection: 'column', gap: 18}}>
        <div style={{fontSize: 54, fontWeight: 800, color: COLORS.heroInk, letterSpacing: '-0.03em', lineHeight: 1.06}}>
          Back up anywhere you own.
        </div>
        <div style={{fontSize: 23, color: COLORS.heroMuted, marginBottom: 6}}>
          No subscriptions, no accounts, no vendor lock-in.
        </div>

        <div style={{display: 'flex', flexDirection: 'column', gap: 12}}>
          {targets.map((t, idx) => (
            <div
              key={t.title}
              style={{
                backgroundColor: 'rgba(16, 71, 64, 0.72)',
                border: '1px solid rgba(203, 229, 223, 0.28)',
                borderRadius: 16,
                padding: '16px 20px',
                opacity: interpolate(frame, [(0.15 + idx * 0.2) * fps, (0.55 + idx * 0.2) * fps], [0, 1], {
                  extrapolateLeft: 'clamp',
                  extrapolateRight: 'clamp',
                }),
                translate: `${interpolate(frame, [(0.15 + idx * 0.2) * fps, (0.55 + idx * 0.2) * fps], [-24, 0], {
                  extrapolateLeft: 'clamp',
                  extrapolateRight: 'clamp',
                  easing: Easing.bezier(0.16, 1, 0.3, 1),
                })}px 0px`,
              }}
            >
              <div style={{fontSize: 22, fontWeight: 700, color: COLORS.heroInk}}>{t.title}</div>
              <div style={{fontSize: 17, color: COLORS.heroMuted, marginTop: 3}}>{t.sub}</div>
            </div>
          ))}
        </div>
      </div>

      <PhoneFrame
        screenshot="phone-targets-bottom.png"
        width={254}
        style={{
          translate: `0px ${interpolate(frame, [0, 0.75 * fps], [44, 0], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          })}px`,
        }}
      />
    </AbsoluteFill>
  );
};

const ZeroStagingResumeScene: React.FC = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();

  // Dramatize live disconnect at 62% and seamless byte-offset resume to 100%!
  const progressPct = Math.round(
    interpolate(
      frame,
      [0.2 * fps, 1.55 * fps, 2.55 * fps, 3.85 * fps],
      [0, 62, 62, 100],
      {
        extrapolateLeft: 'clamp',
        extrapolateRight: 'clamp',
        easing: Easing.bezier(0.25, 1, 0.5, 1),
      }
    )
  );
  const isDisconnected = frame >= 1.55 * fps && frame < 2.45 * fps;
  const isResumed = frame >= 2.45 * fps && progressPct < 100;
  const isVerified = progressPct >= 100;
  const doneGb = ((34.77 * progressPct) / 100).toFixed(2);

  const statusText = isDisconnected
    ? 'USB-C cable unplugged at 62% — checkpoint saved'
    : isResumed
      ? 'Reconnected — resuming from exact byte offset (21.56 GB skipped)'
      : isVerified
        ? 'Transfer complete — all 2,047 files SHA-256 verified'
        : 'Streaming 64 KB chunks over USB-C (0 MB temp on phone)';

  const barColor = isDisconnected ? COLORS.ochreDark : COLORS.patina;

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.basaltBg,
        fontFamily: FONTS.sans,
        padding: '58px 80px',
        display: 'flex',
        flexDirection: 'column',
        justifyContent: 'space-between',
      }}
    >
      <div>
        <div style={{fontSize: 54, fontWeight: 800, color: COLORS.basaltInk, letterSpacing: '-0.03em', lineHeight: 1.08}}>
          Zero phone temp space.
          <br />
          Resumes if the cable disconnects.
        </div>
        <div style={{fontSize: 23, color: COLORS.basaltMuted, marginTop: 12}}>
          Smart compression shrinks docs &amp; logs while streaming JPEG/MP4/APK at full speed—even on a nearly full phone.
        </div>
      </div>

      {/* Live Transfer + Disconnect/Resume Dramatization */}
      <div
        style={{
          backgroundColor: COLORS.basaltSurface,
          border: `2px solid ${barColor}`,
          borderRadius: 22,
          padding: '28px 32px',
          display: 'flex',
          flexDirection: 'column',
          gap: 16,
        }}
      >
        <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center'}}>
          <div>
            <div style={{fontSize: 24, fontWeight: 700, color: COLORS.basaltInk}}>
              Nothing A142 → MacBook Pro (USB-C)
            </div>
            <div
              style={{
                fontSize: 19,
                fontWeight: 600,
                color: isDisconnected ? COLORS.ochreDark : COLORS.patina,
                marginTop: 4,
              }}
            >
              {statusText}
            </div>
          </div>
          <div style={{fontFamily: FONTS.mono, fontSize: 48, fontWeight: 800, color: barColor}}>
            {progressPct}%
          </div>
        </div>

        <div style={{height: 16, borderRadius: 999, backgroundColor: COLORS.basaltContainer, overflow: 'hidden'}}>
          <div style={{height: '100%', width: `${progressPct}%`, backgroundColor: barColor, borderRadius: 999}} />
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
          <span>{doneGb} GB / 34.77 GB · 2,047 files · {isDisconnected ? '0 MB/s (paused)' : '21.5 MB/s'}</span>
          {isVerified ? (
            <span
              style={{
                backgroundColor: COLORS.heroDark,
                color: COLORS.patina,
                padding: '7px 16px',
                borderRadius: 999,
                fontSize: 16,
                fontWeight: 700,
              }}
            >
              SHA-256 VERIFIED ✓
            </span>
          ) : null}
        </div>
      </div>

      <div style={{display: 'flex', gap: 14}}>
        {['0 MB Phone Staging', 'Smart ZIP (DEFLATE + STORED)', 'Optional AES-256-GCM Vault', 'HTTP Range & .stowpart Resume'].map(
          (b) => (
            <div
              key={b}
              style={{
                flex: 1,
                textAlign: 'center',
                backgroundColor: COLORS.basaltContainer,
                border: `1px solid ${COLORS.basaltHairline}`,
                borderRadius: 14,
                padding: '13px 12px',
                fontSize: 16,
                fontWeight: 600,
                color: COLORS.basaltInk,
              }}
            >
              {b}
            </div>
          )
        )}
      </div>
    </AbsoluteFill>
  );
};

const RestoreAndSplitApkScene: React.FC = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();

  const points = [
    {t: 'Original Photo Dates Preserved', s: 'Restores exact lastModified timestamps & triggers MediaScanner'},
    {t: 'Contacts, Call Logs & Calendar', s: 'Native Android provider import with smart deduplication'},
    {t: 'Full Play Store Split-APK Support', s: 'Backs up base + split_config APKs & installs via PackageInstaller'},
    {t: 'Delete All Restored Files in 1 Tap', s: 'Room ledger tracks restored files for clean instant removal'},
  ];

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.linenBg,
        fontFamily: FONTS.sans,
        padding: '48px 68px',
        display: 'flex',
        flexDirection: 'row',
        alignItems: 'center',
        justifyContent: 'space-between',
        gap: 44,
      }}
    >
      <div style={{display: 'flex', gap: 18}}>
        <PhoneFrame
          screenshot="phone-restore.png"
          width={215}
          style={{
            translate: `0px ${interpolate(frame, [0, 0.7 * fps], [42, -8], {
              extrapolateLeft: 'clamp',
              extrapolateRight: 'clamp',
              easing: Easing.bezier(0.16, 1, 0.3, 1),
            })}px`,
          }}
        />
        <PhoneFrame
          screenshot="phone-settings.png"
          width={215}
          style={{
            translate: `0px ${interpolate(frame, [0.15 * fps, 0.85 * fps], [60, 14], {
              extrapolateLeft: 'clamp',
              extrapolateRight: 'clamp',
              easing: Easing.bezier(0.16, 1, 0.3, 1),
            })}px`,
          }}
        />
      </div>

      <div style={{flex: 1, display: 'flex', flexDirection: 'column', gap: 16}}>
        <div style={{fontSize: 48, fontWeight: 800, color: COLORS.ink, letterSpacing: '-0.03em', lineHeight: 1.08}}>
          Restore that actually works.
        </div>
        <div style={{display: 'flex', flexDirection: 'column', gap: 12, marginTop: 4}}>
          {points.map((pt, i) => (
            <div
              key={pt.t}
              style={{
                backgroundColor: COLORS.linenLowest,
                border: `1.5px solid ${COLORS.hairline}`,
                borderRadius: 16,
                padding: '14px 18px',
                opacity: interpolate(frame, [(0.15 + i * 0.16) * fps, (0.5 + i * 0.16) * fps], [0, 1], {
                  extrapolateLeft: 'clamp',
                  extrapolateRight: 'clamp',
                }),
              }}
            >
              <div style={{fontSize: 20, fontWeight: 700, color: COLORS.pinePrimary}}>{pt.t}</div>
              <div style={{fontSize: 16, color: COLORS.inkMuted, marginTop: 3}}>{pt.s}</div>
            </div>
          ))}
        </div>
      </div>
    </AbsoluteFill>
  );
};

const DownloadOutroScene: React.FC = () => {
  const frame = useCurrentFrame();
  const {fps} = useVideoConfig();

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.pinePrimary,
        fontFamily: FONTS.sans,
        padding: '64px 92px',
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'center',
        textAlign: 'center',
        gap: 24,
      }}
    >
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          gap: 18,
          scale: interpolate(frame, [0, 0.55 * fps], [0.88, 1], {
            extrapolateLeft: 'clamp',
            extrapolateRight: 'clamp',
            easing: Easing.spring({damping: 200}),
          }),
        }}
      >
        <StowLogoMark size={78} />
        <div style={{fontSize: 60, fontWeight: 800, color: COLORS.heroInk, letterSpacing: '-0.03em'}}>Stow</div>
      </div>

      <div style={{fontSize: 58, fontWeight: 800, color: COLORS.heroInk, letterSpacing: '-0.03em', lineHeight: 1.08}}>
        Private. Offline. Verifiable.
      </div>

      <div style={{fontSize: 25, color: COLORS.heroMuted, maxWidth: 880, lineHeight: 1.4}}>
        100% Free &amp; Open Source · Signed Android APK + Desktop Apps + Built-In GitHub Auto-Updater
      </div>

      <div style={{display: 'flex', gap: 14, flexWrap: 'wrap', justifyContent: 'center', marginTop: 6}}>
        {['Android 8–16 APK', 'macOS .dmg', 'Windows .exe', 'Linux AppImage / .deb'].map((pill) => (
          <div
            key={pill}
            style={{
              backgroundColor: COLORS.linenLowest,
              color: COLORS.pinePrimary,
              padding: '12px 22px',
              borderRadius: 999,
              fontSize: 20,
              fontWeight: 800,
            }}
          >
            {pill}
          </div>
        ))}
      </div>

      <div
        style={{
          marginTop: 10,
          backgroundColor: COLORS.heroDark,
          color: COLORS.patina,
          padding: '14px 28px',
          borderRadius: 999,
          fontFamily: FONTS.mono,
          fontSize: 24,
          fontWeight: 700,
          border: '1px solid rgba(92, 209, 190, 0.35)',
        }}
      >
        github.com/the-geeky-couldron/stow
      </div>
    </AbsoluteFill>
  );
};

export const StowShowcaseLong: React.FC = () => {
  const {fps} = useVideoConfig();
  const t = Math.round(0.5 * fps);

  return (
    <TransitionSeries>
      <TransitionSeries.Sequence name="Hook" durationInFrames={Math.round(3.2 * fps)}>
        <HookScene />
      </TransitionSeries.Sequence>
      <TransitionSeries.Transition presentation={fade()} timing={linearTiming({durationInFrames: t})} />
      <TransitionSeries.Sequence name="Material 3 Showcase" durationInFrames={Math.round(4.0 * fps)}>
        <MaterialDesignScene />
      </TransitionSeries.Sequence>
      <TransitionSeries.Transition presentation={fade()} timing={linearTiming({durationInFrames: t})} />
      <TransitionSeries.Sequence name="Destinations" durationInFrames={Math.round(4.0 * fps)}>
        <DestinationsScene />
      </TransitionSeries.Sequence>
      <TransitionSeries.Transition presentation={fade()} timing={linearTiming({durationInFrames: t})} />
      <TransitionSeries.Sequence name="Zero-Staging & Disconnect Resume" durationInFrames={Math.round(4.8 * fps)}>
        <ZeroStagingResumeScene />
      </TransitionSeries.Sequence>
      <TransitionSeries.Transition presentation={fade()} timing={linearTiming({durationInFrames: t})} />
      <TransitionSeries.Sequence name="Restore & Split APKs" durationInFrames={Math.round(4.2 * fps)}>
        <RestoreAndSplitApkScene />
      </TransitionSeries.Sequence>
      <TransitionSeries.Transition presentation={fade()} timing={linearTiming({durationInFrames: t})} />
      <TransitionSeries.Sequence name="Download Outro" durationInFrames={Math.round(3.8 * fps)}>
        <DownloadOutroScene />
      </TransitionSeries.Sequence>
    </TransitionSeries>
  );
};
