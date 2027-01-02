export function readProfile(hash) {
  const match = /^#\/user\/([1-9]\d*)(?:\/(articles|activities|collections|history|liked-articles|following|followers))?$/.exec(hash);
  return match ? { id: match[1], section: match[2] || 'articles' } : null;
}

export function profileUrl(id, section = 'articles') {
  return `#/user/${encodeURIComponent(id)}${section === 'articles' ? '' : '/' + section}`;
}
