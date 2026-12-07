import React from 'react';
import {Img, staticFile} from 'remotion';

export const COLORS = {
  linenBg: '#F6F4EE',
  linenLowest: '#FFFDF9',
  linenLow: '#F0EDE5',
  linenContainer: '#EAE6DC',
  hairline: '#D6D1C4',
  ink: '#1A2220',
  inkMuted: '#4E5A57',
  pinePrimary: '#165B52',
  pineContainer: '#CBE5DF',
  pineOnContainer: '#0A3630',
  heroDark: '#104740',
  heroInk: '#F5FBF9',
  heroMuted: '#D5EDE8',
  ochre: '#9A5508',
  ochreDark: '#F3B75E',
  ochreOnDark: '#3B2200',
  basaltBg: '#111514',
  basaltSurface: '#151B19',
  basaltContainer: '#1F2725',
  basaltHairline: '#333F3C',
  basaltInk: '#E6ECEA',
  basaltMuted: '#A8B7B3',
  patina: '#5CD1BE',
  stripPhotos: '#9BE3D5',
  stripDocs: '#F6C177',
  stripComms: '#E7F5F2',
  stripOther: '#77B4C9',
} as const;

export const FONTS = {
  sans: "-apple-system, BlinkMacSystemFont, 'SF Pro Display', 'Segoe UI', Roboto, Helvetica, Arial, sans-serif",
  mono: "ui-monospace, SFMono-Regular, 'SF Mono', 'Roboto Mono', Menlo, Consolas, monospace",
} as const;

export const StowLogoMark: React.FC<{size?: number}> = ({size = 72}) => (
  <svg width={size} height={size} viewBox="0 0 108 108" fill="none">
    <rect width="108" height="108" rx="24" fill={COLORS.pinePrimary} />
    <rect x="27" y="42" width="54" height="37" rx="6" fill={COLORS.linenBg} />
    <rect x="25" y="31" width="58" height="10" rx="4" fill={COLORS.pineContainer} />
    <rect x="42" y="51" width="24" height="6" rx="3" fill={COLORS.pinePrimary} />
    <path
      d="M45 67 L51 72 L64 61"
      stroke={COLORS.pinePrimary}
      strokeWidth="3.6"
      strokeLinecap="round"
      strokeLinejoin="round"
    />
    <circle cx="71" cy="52" r="3.6" fill="#D9822B" />
  </svg>
);

export const PhoneFrame: React.FC<{
  screenshot: string;
  width: number;
  label?: string;
  darkBorder?: boolean;
  style?: React.CSSProperties;
}> = ({screenshot, width, label, darkBorder = false, style}) => {
  const height = Math.round(width * (2400 / 1080));
  const radius = Math.round(width * 0.115);
  const pad = Math.max(7, Math.round(width * 0.032));

  return (
    <div
      style={{
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        gap: 14,
        ...style,
      }}
    >
      <div
        style={{
          width: width + pad * 2,
          height: height + pad * 2,
          borderRadius: radius + pad,
          backgroundColor: darkBorder ? '#0B0E0D' : '#1A201E',
          padding: pad,
          border: darkBorder ? '1.5px solid #2D3835' : '1.5px solid #35403C',
          boxShadow: '0 24px 54px rgba(17, 21, 20, 0.24)',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
        }}
      >
        <div
          style={{
            width,
            height,
            borderRadius: radius,
            overflow: 'hidden',
            backgroundColor: '#111514',
          }}
        >
          <Img
            src={staticFile(`screenshots/${screenshot}`)}
            style={{width: '100%', height: '100%', objectFit: 'cover'}}
          />
        </div>
      </div>
      {label ? (
        <div
          style={{
            fontFamily: FONTS.sans,
            fontSize: 18,
            fontWeight: 600,
            color: COLORS.ink,
            letterSpacing: '-0.01em',
          }}
        >
          {label}
        </div>
      ) : null}
    </div>
  );
};
