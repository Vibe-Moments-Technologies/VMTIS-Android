const media = matchMedia('(prefers-color-scheme: dark)');
const picker = document.querySelector('#theme');
try {
  const saved = localStorage.getItem('vmtis-theme');
  if (saved === 'dark' || saved === 'light') picker.value = saved;
} catch { /* Storage may be disabled. */ }

function applyTheme() {
  const dark = picker.value === 'system' ? media.matches : picker.value === 'dark';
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
  try { localStorage.setItem('vmtis-theme', picker.value); } catch { /* Session only. */ }
});
