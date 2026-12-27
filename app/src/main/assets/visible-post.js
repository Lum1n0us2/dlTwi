// Executed only on the requested X status. Return visible media, never account data.
(function (id) {
  'use strict'
  const site = /^https:\/\/(?:(?:www|mobile)\.)?(?:x|twitter)\.com$/
  const path = /^\/([a-z0-9_]{1,15}|i\/web)\/status\/([1-9][0-9]{0,19})(?:\/(video|photo)\/[1-4])?\/?$/i
  const target = location.pathname.match(path)
  if (!target || target[2] !== id || !site.test(location.origin)) return null

  const container = 'article,[data-testid="tweet"]'
  const playerBox = '[data-testid="videoComponent"],[data-testid="videoPlayer"]'
  const excluded = '[data-testid="quoteTweet"],[data-testid="card.wrapper"],[data-testid="tweetText"]'
  const page = location.origin + location.pathname
  function status(link, includeViews = false) {
    if (!link) return null
    try {
      const url = new URL(link.getAttribute('href'), location.origin)
      const pathname = includeViews ? url.pathname.replace(/\/analytics\/?$/, '') : url.pathname
      return site.test(url.origin) ? pathname.match(path) : null
    } catch (_) { return null }
  }
  function blurred(el) {
    const filter = getComputedStyle(el).filter || ''
    // X can leave a zero-radius filter in place after the viewer confirms a warning.
    return /blur\(/i.test(filter.replace(/blur\(\s*0(?:\.0+)?(?:px|em|rem)?\s*\)/gi, ''))
  }
  function shown(el) {
    if (!el || !el.getClientRects().length) return false
    for (let node = el; node; node = node.parentElement) {
      const style = getComputedStyle(node)
      if (node.hidden || style.visibility === 'hidden' || style.display === 'none' ||
          style.opacity === '0' || blurred(node)) return false
    }
    return true
  }
  function belongs(el, article) {
    if (el.closest(container) !== article || el.closest(excluded)) return false
    const link = el.closest('a[href]')
    if (link && status(link, true)?.[2] !== id) return false
    const nested = el.closest('[role="link"]')
    return !nested || nested === article || nested.tagName === 'A' || !article.contains(nested) ||
      !!status(link)?.[3]
  }
  function imageURL(el) {
    return el?.currentSrc || el?.getAttribute('src') || el?.src || ''
  }
  function backgroundURL(el) {
    return el?.style.backgroundImage?.match(/https:\/\/pbs\.twimg\.com\/[^"')]+/)?.[0] || ''
  }
  const posterPath = /^https:\/\/pbs\.twimg\.com\/(?:(ext_tw_video|amplify_video)_thumb\/(\d+)\/|tweet_video_thumb\/([a-zA-Z0-9_-]+)\.)/
  function streams(poster) {
    const key = poster.match(posterPath)
    if (!key || typeof performance === 'undefined' || !performance.getEntriesByType) return []
    const prefix = 'https://video.twimg.com/' + (key[3] ? 'tweet_video/' + key[3] + '.' : key[1] + '/' + key[2] + '/')
    return performance.getEntriesByType('resource').map(e => e.name)
      .filter(url => url.startsWith(prefix) && /(?:\/pl\/[^/?]+\.m3u8|\.mp4)(?:\?|$)/i.test(url))
      .slice(-8)
  }
  function readMovie(wrapper) {
    const player = wrapper.tagName === 'VIDEO' ? wrapper : wrapper.querySelector('video')
    if (player && !shown(player)) return null
    const thumb = wrapper.querySelector('img[src*="_thumb/"]')
    const background = wrapper.querySelector('[style*="_thumb/"]')
    if (thumb && !player && !shown(thumb)) return null
    const poster = [player?.poster, shown(thumb) && imageURL(thumb), shown(background) && backgroundURL(background)]
      .find(url => url && posterPath.test(url)) || ''
    const sources = [player?.currentSrc, player?.src, player?.getAttribute('src'),
      ...(player?.querySelectorAll('source[src]') || [])].map(v => typeof v === 'string' ? v : v?.getAttribute('src'))
    const url = sources.find(src => src?.startsWith('https://video.twimg.com/')) || ''
    if (!player && !poster && !wrapper.matches('[data-testid="videoPlayer"]')) return null
    return {type: 'video', thumbnail_url: poster, streams: streams(poster),
      duration: Math.floor(player?.duration || 0), url}
  }

  let pending = null
  for (const article of document.querySelectorAll(container)) {
    if (article.closest(excluded) || article.parentElement?.closest(container) || !shown(article)) continue
    // A detail page may use an unlinked time, or show a quote's timestamp first.
    // Without an exact self-link, only accept individually linked media for this id.
    const stamps = [...article.querySelectorAll('a[href] time')].filter(t =>
      t.closest(container) === article && !t.closest(excluded) && shown(t))
      .map(t => status(t.closest('a[href]'))).filter(Boolean)
    // A detail view can put its only permalink on the view count. A warning can
    // blur a link. Match its post number here and check visibility separately.
    const selfLinks = [...article.querySelectorAll('a[href]')].filter(a =>
      belongs(a, article) && a.getClientRects().length)
      .map(a => status(a, true)).filter(s => s?.[2] === id)
    const stamp = stamps.find(s => s[2] === id) || selfLinks.find(s => !s[3])
    if (!stamp && stamps.length) continue
    const proof = stamp || selfLinks.find(s => s[3])
    if (!proof) continue
    const author = /^i(\/web)?$/.test(proof[1]) ? '' : proof[1]
    const media = []
    const result = {page, author, media}
    const warnings = article.querySelectorAll('[data-testid="sensitiveMediaWarning"],[data-testid="sensitiveMediaInterstitial"],[data-testid="contentWarning"]')
    const show = [...article.querySelectorAll('button,[role="button"]')].some(button =>
      belongs(button, article) && shown(button) &&
      /^(?:보기|표시|콘텐츠 보기|미디어 보기|민감한 콘텐츠 보기|show|show media|view content)$/i.test(
        (button.getAttribute('aria-label') || button.textContent).trim()))
    if (show || [...warnings].some(el => belongs(el, article) && shown(el))) {
      pending = {...result, state: 'warning'}
      continue
    }

    const seen = new Set()
    let obscured = false
    const candidates = article.querySelectorAll('img,video,[data-testid="tweetPhoto"] [style*="/media/"],' + playerBox)
    for (const el of candidates) {
      if (!belongs(el, article)) continue
      const link = status(el.closest('a[href]'))
      if (!stamp && !(link && link[2] === id && link[3])) continue
      if (!shown(el)) {
        for (let n = el; n && n !== article; n = n.parentElement) {
          if (blurred(n)) { obscured = true; break }
        }
        continue
      }
      const isThumb = el.tagName === 'IMG' && posterPath.test(imageURL(el)) &&
        el.closest('[data-testid="tweetPhoto"]')
      const background = el.tagName !== 'IMG' && el.tagName !== 'VIDEO' &&
        el.closest('[data-testid="tweetPhoto"]') && backgroundURL(el)
      if (background || (el.tagName === 'IMG' && !isThumb)) {
        const url = background || imageURL(el)
        if (!url.startsWith('https://pbs.twimg.com/media/')) continue
        if (link?.[3] !== 'photo' && !el.closest('[data-testid="tweetPhoto"]')) continue
        const key = url.split('?')[0]
        if (seen.has(key)) continue
        seen.add(key)
        media.push({type: 'photo', url, width: el.naturalWidth, height: el.naturalHeight})
      } else {
        const wrapper = el.closest('[data-testid="tweetPhoto"]') ||
          el.closest('[data-testid="videoComponent"]') || el.closest(playerBox) || el
        if (seen.has(wrapper) || !belongs(wrapper, article)) continue
        const movie = readMovie(wrapper)
        if (!movie) continue
        seen.add(wrapper)
        media.push(movie)
      }
      if (media.length === 4) break
    }
    if (media.length) return result
    if (obscured) pending = {...result, state: 'warning'}
    else if (!pending) pending = result
  }
  return pending
})
