// Run only after the user presses the button on the selected X status.
(function (id) {
  'use strict'
  const path = /^\/([a-z0-9_]{1,15}|i\/web)\/status\/([1-9][0-9]{0,19})(?:\/(?:video|photo)\/[1-4])?\/?$/i
  const target = location.pathname.match(path)
  if (!target || target[2] !== id || !/^https:\/\/(www\.|mobile\.)?x\.com$/.test(location.origin)) return null

  const match = link => {
    if (!link) return null
    const url = new URL(link.getAttribute('href'), location.origin)
    const status = url.origin === location.origin && url.pathname.match(path)
    return status && status[2] === id ? status[1] : null
  }
  const shown = node => {
    if (!node.getClientRects().length) return false
    for (let el = node; el && el.tagName !== 'ARTICLE'; el = el.parentElement) {
      const style = getComputedStyle(el)
      if (el.hidden || style.visibility === 'hidden' || style.display === 'none' ||
          style.opacity === '0' || style.filter.includes('blur(')) return false
    }
    return true
  }
  for (const article of document.querySelectorAll('article[data-testid="tweet"]')) {
    const clock = article.querySelector('a[href] time')
    const author = clock && match(clock.closest('a[href]'))
    if (!author || !shown(article)) continue
    const media = []
    for (const el of article.querySelectorAll('img,video,[data-testid="videoPlayer"]')) {
      if (el.closest('article') !== article || el.closest('[data-testid="quoteTweet"]')) continue
      const linked = el.closest('a[href]')
      if (linked && !match(linked)) continue
      const nested = el.closest('[role="link"]')
      if (nested && nested !== article && nested.tagName !== 'A' && article.contains(nested)) continue
      if (!shown(el)) continue
      if (el.tagName === 'IMG') {
        const url = el.currentSrc || el.src || ''
        if (!url.startsWith('https://pbs.twimg.com/media/')) continue
        if (!linked && !el.closest('[data-testid="tweetPhoto"]')) continue
        media.push({type: 'photo', url, width: el.naturalWidth, height: el.naturalHeight})
      } else {
        if (el.tagName === 'VIDEO' && el.closest('[data-testid="videoPlayer"]')) continue
        const player = el.tagName === 'VIDEO' ? el : el.querySelector('video')
        const wrapper = el.closest('[data-testid="videoComponent"]') || el
        const poster = player?.poster || wrapper.querySelector('img[src*="_thumb/"]')?.src ||
          wrapper.querySelector('[style*="_thumb/"]')?.style.backgroundImage?.match(/https:\/\/pbs\.twimg\.com\/[^"')]+/)?.[0] || ''
        const src = player?.currentSrc || player?.src || ''
        const key = poster.match(/^https:\/\/pbs\.twimg\.com\/(ext_tw_video|amplify_video)_thumb\/(\d+)\//)
        const streams = key && typeof performance !== 'undefined'
          ? performance.getEntriesByType('resource').map(e => e.name)
            .filter(url => url.startsWith('https://video.twimg.com/' + key[1] + '/' + key[2] + '/') &&
              /\/pl\/[^/]+\.m3u8(?:\?|$)/.test(url)).slice(-4)
          : []
        media.push({type: 'video', thumbnail_url: poster, streams, duration: Math.floor(player?.duration || 0),
          url: src.startsWith('https://video.twimg.com/') ? src : ''})
      }
      if (media.length === 4) break
    }
    return {page: location.origin + location.pathname, author: /^i(\/web)?$/.test(author) ? '' : author, media}
  }
  return null
})
