export function highlightNickname(nickname, keyword) {
  const terms = keyword.trim().split(/\s+/u).filter(Boolean);
  if (!terms.length) return [{ text: nickname, highlighted: false }];

  const alternatives = terms
    .sort((a, b) => b.length - a.length)
    .map(term => term.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'))
    .join('|');
  const matches = new RegExp(`(${alternatives})`, 'giu');

  return nickname.split(matches)
    .map((text, index) => ({ text, highlighted: index % 2 === 1 }))
    .filter(part => part.text);
}
