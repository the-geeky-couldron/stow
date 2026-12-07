import React from 'react';
import {AbsoluteFill} from 'remotion';
import {COLORS, FONTS, PhoneFrame, StowLogoMark} from './tokens';

export const HeroBanner: React.FC = () => (
  <AbsoluteFill
    style={{
      backgroundColor: COLORS.linenBg,
      fontFamily: FONTS.sans,
      padding: '54px 72px',
      display: 'flex',
      flexDirection: 'row',
      alignItems: 'center',
      justifyContent: 'space-between',
      gap: 48,
      overflow: 'hidden',
    }}
  >
    <div style={{flex: 1, display: 'flex', flexDirection: 'column', gap: 22}}>
      <div style={{display: 'flex', alignItems: 'center', gap: 18}}>
        <StowLogoMark size={68} />
        <div>
          <div style={{fontSize: 46, fontWeight: 800, color: COLORS.pinePrimary, letterSpacing: '-0.03em', lineHeight: 1}}>
            Stow
          </div>
          <div style={{fontSize: 18, color: COLORS.inkMuted, fontWeight: 500, marginTop: 4}}>
            Android + Windows · macOS · Linux
          </div>
        </div>
      </div>

      <div
        style={{
          fontSize: 64,
          fontWeight: 800,
          color: COLORS.ink,
          lineHeight: 1.06,
          letterSpacing: '-0.035em',
        }}
      >
        Offline whole-phone backup you can verify.
      </div>

      <div style={{fontSize: 24, color: COLORS.inkMuted, lineHeight: 1.42, maxWidth: 680}}>
        Back up photos, videos, documents, contacts, call logs, calendar, SMS, and Play Store Split APKs to USB-C drives, microSD cards, or your laptop—with zero cloud and zero temp space on your phone.
      </div>

      <div style={{display: 'flex', gap: 12, flexWrap: 'wrap', marginTop: 4}}>
        <span
          style={{
            backgroundColor: COLORS.pinePrimary,
            color: COLORS.heroInk,
            padding: '10px 18px',
            borderRadius: 999,
            fontSize: 17,
            fontWeight: 700,
          }}
        >
          SHA-256 Verified
        </span>
        <span
          style={{
            backgroundColor: COLORS.ochre,
            color: COLORS.heroInk,
            padding: '10px 18px',
            borderRadius: 999,
            fontSize: 17,
            fontWeight: 700,
          }}
        >
          Resumable USB-C
        </span>
        <span
          style={{
            backgroundColor: COLORS.pineContainer,
            color: COLORS.pineOnContainer,
            padding: '10px 18px',
            borderRadius: 999,
            fontSize: 17,
            fontWeight: 700,
          }}
        >
          Smart Compression · AES-256
        </span>
      </div>
    </div>

    <div style={{display: 'flex', gap: 22, alignItems: 'center'}}>
      <PhoneFrame screenshot="phone.png" width={270} style={{translate: '0px -12px'}} />
      <PhoneFrame screenshot="phone-dark.png" width={270} darkBorder style={{translate: '0px 18px'}} />
    </div>
  </AbsoluteFill>
);

export const ScreensShowcase: React.FC = () => (
  <AbsoluteFill
    style={{
      backgroundColor: COLORS.linenBg,
      fontFamily: FONTS.sans,
      padding: '48px 56px',
      display: 'flex',
      flexDirection: 'column',
      justifyContent: 'space-between',
    }}
  >
    <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'baseline'}}>
      <div style={{fontSize: 38, fontWeight: 800, color: COLORS.ink, letterSpacing: '-0.025em'}}>
        Archival Conservation Ledger · Material Design 3
      </div>
      <div style={{fontFamily: FONTS.mono, fontSize: 18, color: COLORS.pinePrimary, fontWeight: 600}}>
        Android 8.0 – 16 · Phone &amp; Tablet
      </div>
    </div>

    <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 24, marginTop: 18}}>
      <PhoneFrame screenshot="phone.png" width={310} label="Backup Ledger (Light)" />
      <PhoneFrame screenshot="phone-dark.png" width={310} darkBorder label="Basalt Dark Theme" />
      <PhoneFrame screenshot="phone-targets-bottom.png" width={310} label="USB-C & Wi-Fi QR Link" />
      <PhoneFrame screenshot="phone-settings.png" width={310} label="Smart Compression & Vault" />
    </div>
  </AbsoluteFill>
);

export const ArchitectureDiagram: React.FC = () => {
  const columns = [
    {
      title: '1. Android Source',
      badge: '0 MB temp space',
      badgeBg: COLORS.pineContainer,
      badgeFg: COLORS.pineOnContainer,
      rows: [
        ['Photos & Videos', 'Original EXIF + mtime'],
        ['Documents & Audio', 'PDF, Office, Recordings'],
        ['Contacts & Calendar', 'vCard .vcf + iCal .ics'],
        ['Call Logs & SMS', 'JSON / XML / CSV'],
        ['Play Store Apps', 'Full Split-APK *.apks/'],
      ],
    },
    {
      title: '2. Zero-Staging Stream',
      badge: '64 KB RAM buffer',
      badgeBg: COLORS.ochre,
      badgeFg: '#FFFFFF',
      rows: [
        ['Smart Compression', 'DEFLATE docs & logs'],
        ['Fast Media Passthrough', 'STORED JPEG/MP4/APK'],
        ['Optional Encryption', 'AES-256-GCM (STOW1)'],
        ['Integrity Receipts', 'Per-file SHA-256'],
        ['Disconnect Resume', 'HTTP Range & .stowpart'],
      ],
    },
    {
      title: '3. Your Destinations',
      badge: '1x storage size',
      badgeBg: COLORS.pinePrimary,
      badgeFg: COLORS.heroInk,
      rows: [
        ['USB-C OTG Drives', 'Direct SAF streaming'],
        ['microSD Cards', 'Removable volume sync'],
        ['Mac / Win / Linux', 'USB-C adb Desktop App'],
        ['Browser Portal', 'QR + 6-digit PIN LAN'],
        ['SMB2/3 & SFTP', 'Direct NAS / Share push'],
      ],
    },
  ];

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.basaltBg,
        fontFamily: FONTS.sans,
        padding: '44px 60px',
        display: 'flex',
        flexDirection: 'column',
        justifyContent: 'center',
        gap: 32,
      }}
    >
      <div>
        <div style={{fontSize: 40, fontWeight: 800, color: COLORS.basaltInk, letterSpacing: '-0.025em'}}>
          Zero-Staging Smart Compression &amp; Byte-Resumable Pipeline
        </div>
        <div style={{fontSize: 20, color: COLORS.basaltMuted, marginTop: 8}}>
          Works even when your phone has under 500 MB free — and resumes cleanly if a USB cable unplugs mid-transfer.
        </div>
      </div>

      <div style={{display: 'flex', alignItems: 'stretch', gap: 22}}>
        {columns.map((col, idx) => (
          <React.Fragment key={col.title}>
            <div
              style={{
                flex: 1,
                backgroundColor: COLORS.basaltSurface,
                border: `1.5px solid ${COLORS.basaltHairline}`,
                borderRadius: 20,
                overflow: 'hidden',
                display: 'flex',
                flexDirection: 'column',
              }}
            >
              <div
                style={{
                  padding: '20px 22px',
                  borderBottom: `1px solid ${COLORS.basaltHairline}`,
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center',
                }}
              >
                <div style={{fontSize: 22, fontWeight: 700, color: COLORS.basaltInk}}>{col.title}</div>
                <span
                  style={{
                    backgroundColor: col.badgeBg,
                    color: col.badgeFg,
                    fontFamily: FONTS.mono,
                    fontSize: 13,
                    fontWeight: 700,
                    padding: '5px 11px',
                    borderRadius: 999,
                  }}
                >
                  {col.badge}
                </span>
              </div>
              {col.rows.map(([k, v], rIdx) => (
                <div
                  key={k}
                  style={{
                    padding: '15px 22px',
                    borderBottom: rIdx < col.rows.length - 1 ? `1px solid ${COLORS.basaltContainer}` : 'none',
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    gap: 12,
                  }}
                >
                  <span style={{fontSize: 17, fontWeight: 600, color: COLORS.basaltInk}}>{k}</span>
                  <span style={{fontSize: 14, fontFamily: FONTS.mono, color: COLORS.patina}}>{v}</span>
                </div>
              ))}
            </div>
            {idx < columns.length - 1 ? (
              <div
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  fontFamily: FONTS.mono,
                  fontSize: 32,
                  fontWeight: 700,
                  color: COLORS.patina,
                }}
              >
                →
              </div>
            ) : null}
          </React.Fragment>
        ))}
      </div>
    </AbsoluteFill>
  );
};

export const DesktopPreview: React.FC = () => {
  const categories = [
    ['Photos & Videos', '1,420 items', '24.80 GB'],
    ['Documents & Downloads', '318 items', '4.12 GB'],
    ['Installed Apps (Split APKs)', '74 apps', '4.95 GB'],
    ['Audio, Contacts, SMS & Calendar', '235 items', '900 MB'],
  ];

  return (
    <AbsoluteFill
      style={{
        backgroundColor: COLORS.linenContainer,
        fontFamily: FONTS.sans,
        padding: '44px 68px',
        display: 'flex',
        flexDirection: 'column',
        justifyContent: 'center',
        alignItems: 'center',
      }}
    >
      {/* Native Desktop Window Frame */}
      <div
        style={{
          width: '100%',
          height: '100%',
          borderRadius: 20,
          backgroundColor: COLORS.linenBg,
          border: `1.5px solid ${COLORS.hairline}`,
          boxShadow: '0 28px 64px rgba(17, 21, 20, 0.22)',
          overflow: 'hidden',
          display: 'flex',
          flexDirection: 'column',
        }}
      >
        {/* Title bar */}
        <div
          style={{
            height: 44,
            backgroundColor: COLORS.linenLow,
            borderBottom: `1px solid ${COLORS.hairline}`,
            padding: '0 18px',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
          }}
        >
          <div style={{display: 'flex', gap: 8}}>
            <div style={{width: 12, height: 12, borderRadius: 99, backgroundColor: '#E5695E'}} />
            <div style={{width: 12, height: 12, borderRadius: 99, backgroundColor: '#EAB94F'}} />
            <div style={{width: 12, height: 12, borderRadius: 99, backgroundColor: '#5CC36B'}} />
          </div>
          <div style={{fontSize: 13, fontWeight: 600, color: COLORS.inkMuted}}>
            Stow — USB-C Desktop Companion (macOS · Windows · Linux)
          </div>
          <div style={{fontFamily: FONTS.mono, fontSize: 12, color: COLORS.pinePrimary, fontWeight: 600}}>
            v1.1.1
          </div>
        </div>

        {/* App body */}
        <div style={{flex: 1, display: 'grid', gridTemplateColumns: '290px 1fr'}}>
          {/* Left Sidebar */}
          <div
            style={{
              backgroundColor: COLORS.linenContainer,
              borderRight: `1px solid ${COLORS.hairline}`,
              padding: 22,
              display: 'flex',
              flexDirection: 'column',
              gap: 18,
            }}
          >
            <div style={{display: 'flex', alignItems: 'center', gap: 12}}>
              <StowLogoMark size={40} />
              <div>
                <div style={{fontSize: 22, fontWeight: 800, color: COLORS.pinePrimary}}>Stow</div>
                <div style={{fontSize: 13, color: COLORS.inkMuted}}>USB-C Companion</div>
              </div>
            </div>

            <div style={{display: 'flex', flexDirection: 'column', gap: 6}}>
              <div
                style={{
                  backgroundColor: COLORS.pineContainer,
                  color: COLORS.pineOnContainer,
                  padding: '12px 16px',
                  borderRadius: 999,
                  fontSize: 15,
                  fontWeight: 700,
                }}
              >
                Back Up Phone
              </div>
              <div style={{padding: '12px 16px', fontSize: 15, fontWeight: 600, color: COLORS.inkMuted}}>
                Restore to Phone
              </div>
              <div style={{padding: '12px 16px', fontSize: 15, fontWeight: 600, color: COLORS.inkMuted}}>
                Phone Cleanup
              </div>
            </div>

            <div
              style={{
                marginTop: 'auto',
                backgroundColor: COLORS.linenLowest,
                border: `1px solid ${COLORS.hairline}`,
                borderRadius: 16,
                padding: 16,
                display: 'flex',
                flexDirection: 'column',
                gap: 8,
              }}
            >
              <div style={{fontSize: 13, fontWeight: 700, color: COLORS.ink}}>Connected Android</div>
              <div style={{fontSize: 13, color: COLORS.pinePrimary, fontWeight: 600}}>
                Nothing A142 · USB-C Ready
              </div>
              <div
                style={{
                  fontFamily: FONTS.mono,
                  fontSize: 13,
                  backgroundColor: COLORS.linenLow,
                  border: `1px solid ${COLORS.hairline}`,
                  borderRadius: 10,
                  padding: '8px 10px',
                  color: COLORS.ink,
                }}
              >
                PIN 524179 · Paired ✓
              </div>
            </div>
          </div>

          {/* Right Main Area */}
          <div style={{padding: '26px 34px', display: 'flex', flexDirection: 'column', gap: 18}}>
            {/* Active Resumable Transfer Card */}
            <div
              style={{
                backgroundColor: COLORS.linenLowest,
                border: `2px solid ${COLORS.pinePrimary}`,
                borderRadius: 18,
                padding: '18px 22px',
                display: 'flex',
                flexDirection: 'column',
                gap: 10,
              }}
            >
              <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center'}}>
                <div>
                  <div style={{fontSize: 17, fontWeight: 700, color: COLORS.ink}}>
                    Backing up phone over USB-C…
                  </div>
                  <div style={{fontSize: 13, color: COLORS.inkMuted}}>
                    Resumable stream → ~/Backups/Stow (0 MB temp on phone)
                  </div>
                </div>
                <div style={{fontFamily: FONTS.mono, fontSize: 30, fontWeight: 800, color: COLORS.pinePrimary}}>
                  68%
                </div>
              </div>
              <div style={{height: 10, borderRadius: 99, backgroundColor: COLORS.linenContainer, overflow: 'hidden'}}>
                <div style={{width: '68%', height: '100%', backgroundColor: COLORS.pinePrimary}} />
              </div>
              <div style={{display: 'flex', gap: 20, fontFamily: FONTS.mono, fontSize: 13, color: COLORS.inkMuted}}>
                <span style={{color: COLORS.ink, fontWeight: 600}}>23.64 GB / 34.77 GB</span>
                <span style={{color: COLORS.pinePrimary, fontWeight: 600}}>21.5 MB/s</span>
                <span>ETA 8m 35s</span>
              </div>
            </div>

            {/* Hero Summary */}
            <div
              style={{
                backgroundColor: COLORS.pinePrimary,
                color: COLORS.heroInk,
                borderRadius: 20,
                padding: '22px 26px',
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
              }}
            >
              <div>
                <div style={{fontSize: 28, fontWeight: 800, fontFamily: FONTS.mono}}>
                  34.77 GB on Nothing A142
                </div>
                <div style={{fontSize: 15, color: COLORS.heroMuted, marginTop: 4}}>
                  Android 16 · 2,047 items · Smart Compression enabled
                </div>
              </div>
              <div
                style={{
                  backgroundColor: COLORS.ochre,
                  color: '#FFFFFF',
                  padding: '8px 14px',
                  borderRadius: 999,
                  fontSize: 13,
                  fontWeight: 700,
                }}
              >
                Zero phone temp space
              </div>
            </div>

            {/* Inventory Ledger */}
            <div
              style={{
                backgroundColor: COLORS.linenLowest,
                border: `1px solid ${COLORS.hairline}`,
                borderRadius: 18,
                overflow: 'hidden',
              }}
            >
              {categories.map(([title, count, size], idx) => (
                <div
                  key={title}
                  style={{
                    padding: '14px 20px',
                    borderBottom: idx < categories.length - 1 ? `1px solid ${COLORS.hairline}` : 'none',
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                  }}
                >
                  <div>
                    <div style={{fontSize: 15, fontWeight: 600, color: COLORS.ink}}>{title}</div>
                    <div style={{fontSize: 13, color: COLORS.inkMuted}}>{count}</div>
                  </div>
                  <div style={{fontFamily: FONTS.mono, fontSize: 15, fontWeight: 700, color: COLORS.ink}}>
                    {size}
                  </div>
                </div>
              ))}
            </div>
          </div>
        </div>
      </div>
    </AbsoluteFill>
  );
};
