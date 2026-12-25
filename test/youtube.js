// Nachbau der IFrame-API von YouTube fuer den Emulator-Test: gleiche Befehle, dahinter ein gewoehnliches Video.
window.YT = { Player: function (id, o) {
  const v = document.createElement('video');
  v.src = 'http://localhost:8000/video.mp4'; v.style.cssText = 'width:100%;height:100%';
  document.getElementById(id).replaceWith(v);
  Object.assign(this, {
    playVideo: () => v.play(), pauseVideo: () => v.pause(), mute: () => { v.muted = true; }, unMute: () => { v.muted = false; },
    isMuted: () => v.muted, seekTo: t => { v.currentTime = t; }, getCurrentTime: () => v.currentTime, getDuration: () => v.duration || 0,
    getPlayerState: () => v.ended ? 0 : v.paused ? 2 : v.readyState < 3 ? 3 : 1, getVideoData: () => ({ isLive: false }), getPlaybackQuality: () => 'hd720'
  });
  setTimeout(() => o.events.onReady({ target: this }), 300);
} };
onYouTubeIframeAPIReady();
