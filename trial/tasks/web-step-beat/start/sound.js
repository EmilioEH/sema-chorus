// Makes the four sounds. Row 0 kick, 1 snare, 2 hat, 3 clap.
let audio;

function playSound(row) {
  audio = audio || new AudioContext();
  const osc = audio.createOscillator();
  const gain = audio.createGain();
  osc.type = ['sine', 'triangle', 'square', 'sawtooth'][row];
  osc.frequency.value = [60, 180, 4000, 900][row];
  gain.gain.setValueAtTime(0.4, audio.currentTime);
  gain.gain.exponentialRampToValueAtTime(0.001, audio.currentTime + 0.12);
  osc.connect(gain).connect(audio.destination);
  osc.start();
  osc.stop(audio.currentTime + 0.13);
}
