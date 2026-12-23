export function highlightText(value, keyword) {
  const terms = keyword.trim().split(/\s+/u).filter(Boolean);
  if (!terms.length) return [{ text: value, highlighted: false }];

  const alternatives = terms
    .sort((a, b) => b.length - a.length)
    .map(term => term.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'))
    .join('|');
  const matches = new RegExp(`(${alternatives})`, 'giu');

  return value.split(matches)
    .map((text, index) => ({ text, highlighted: index % 2 === 1 }))
    .filter(part => part.text);
}
