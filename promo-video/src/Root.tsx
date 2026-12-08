import React from 'react';
import {Composition, Still} from 'remotion';
import {StowWalkthrough} from './StowWalkthrough';
import {StowShowcaseLong} from './StowShowcaseLong';
import {ArchitectureDiagram, DesktopPreview, HeroBanner, ScreensShowcase} from './Stills';

export const RemotionRoot: React.FC = () => {
  return (
    <>
      <Composition
        id="StowShowcaseLong"
        component={StowShowcaseLong}
        durationInFrames={645}
        fps={30}
        width={1280}
        height={720}
      />
      <Composition
        id="StowWalkthrough"
        component={StowWalkthrough}
        durationInFrames={315}
        fps={30}
        width={1280}
        height={720}
      />
      <Composition
        id="StowWalkthroughGif"
        component={StowWalkthrough}
        durationInFrames={157}
        fps={15}
        width={1280}
        height={720}
      />
      <Still
        id="HeroBanner"
        component={HeroBanner}
        width={1600}
        height={760}
      />
      <Still
        id="ScreensShowcase"
        component={ScreensShowcase}
        width={1600}
        height={920}
      />
      <Still
        id="ArchitectureDiagram"
        component={ArchitectureDiagram}
        width={1600}
        height={540}
      />
      <Still
        id="DesktopPreview"
        component={DesktopPreview}
        width={1440}
        height={900}
      />
    </>
  );
};
