const picker = document.querySelector('#theme');
const modes = [
  ['light', 'Светлая', 'M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0'],
  ['system', 'Как в системе', 'M5 4h14q2 0 2 2v9q0 2-2 2H5q-2 0-2-2V6q0-2 2-2M12 17v4m-4 0h8'],
  ['dark', 'Тёмная', 'M21 13A9 9 0 1 1 11 3a8 8 0 0 0 10 10Z']
];
picker.innerHTML = modes.map(([value, name, path]) => `
  <label title="${name}">
    <input type="radio" name="theme" value="${value}" aria-label="${name}">
    <svg viewBox="0 0 24 24" aria-hidden="true"><path d="${path}"/></svg>
  </label>`).join('');
const choice = picker.elements.theme;
choice.value = 'system';
const media = matchMedia('(prefers-color-scheme: dark)');
try {
  const saved = localStorage.getItem('vmtis-theme');
  if (saved === 'dark' || saved === 'light') choice.value = saved;
} catch { /* Storage may be disabled. */ }

function applyTheme() {
  const dark = choice.value === 'system' ? media.matches : choice.value === 'dark';
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  for (const link of document.querySelectorAll('.screens a')) {
    const file = link.dataset.screen + (dark ? '-dark' : '') + '.png';
    link.href = file;
    link.querySelector('img').src = file;
  }
}
applyTheme();
media.addEventListener('change', applyTheme);
picker.addEventListener('change', () => {
  applyTheme();
  try { localStorage.setItem('vmtis-theme', choice.value); } catch { /* Session only. */ }
});
