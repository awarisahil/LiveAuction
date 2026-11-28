/** Tiny Web Audio blip for outbid/win alerts (no assets needed). */
let ctx = null;

export function beep(kind = 'outbid') {
  try {
    ctx = ctx || new (window.AudioContext || window.webkitAudioContext)();
    if (ctx.state === 'suspended') ctx.resume();
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    const freq = kind === 'win' ? 880 : 440;
    osc.type = 'sine';
    osc.frequency.setValueAtTime(freq, ctx.currentTime);
    if (kind === 'win') {
      osc.frequency.setValueAtTime(1320, ctx.currentTime + 0.12);
    } else {
      osc.frequency.setValueAtTime(330, ctx.currentTime + 0.1);
    }
    gain.gain.setValueAtTime(0.08, ctx.currentTime);
    gain.gain.exponentialRampToValueAtTime(0.0001, ctx.currentTime + 0.35);
    osc.connect(gain).connect(ctx.destination);
    osc.start();
    osc.stop(ctx.currentTime + 0.4);
  } catch {
    // audio unavailable; stay silent
  }
}
