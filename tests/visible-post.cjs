// Run from the repository with linkedom 0.18.12 on NODE_PATH.
const {parseHTML} = require("linkedom")
const assert = require("node:assert/strict")
const {readFileSync} = require("node:fs")
const {runInNewContext} = require("node:vm")
const path = require("node:path")
const script = readFileSync(path.join(__dirname, "../app/src/main/assets/visible-post.js"), "utf8")
const {window} = parseHTML('<html><body></body></html>')
const {document} = window
window.HTMLElement.prototype.getClientRects = () => [{}]
const page = {
  document, URL, location: {origin: "https://x.com", pathname: "/alice/status/42"},
  getComputedStyle: el => ({filter: el.style.filter || "none", display: el.style.display,
    opacity: el.style.opacity, visibility: el.style.visibility})
}
const scan = () => runInNewContext(script + "('42')", page)
const stamp = '<a href="/alice/status/42"><time></time></a>'
const photo = '<a href="/alice/status/42/photo/1"><img src="https://pbs.twimg.com/media/one.jpg"></a>'
const movie = '<div data-testid="videoPlayer"><video poster="https://pbs.twimg.com/ext_tw_video_thumb/123/pu/img/x.jpg"></video></div>'
const post = body => '<article data-testid="tweet">' + body + '</article>'
document.body.innerHTML = post(stamp + photo + movie +
  '<div data-testid="quoteTweet">' + photo + '</div>' +
  '<div style="display:none">' + movie + '</div>' +
  '<div style="filter:blur(10px)">' + photo + '</div>' +
  '<a href="/other/status/999/photo/1"><img src="https://pbs.twimg.com/media/two.jpg"></a>') +
  post(stamp.replace("42", "41") + movie)
document.querySelector("video").poster = document.querySelector("video").getAttribute("poster")
assert.equal(scan().author, "alice")
assert.equal(scan().media.length, 2)
assert.equal(scan().media[0].url, "https://pbs.twimg.com/media/one.jpg")
assert.equal(scan().media[1].thumbnail_url, "https://pbs.twimg.com/ext_tw_video_thumb/123/pu/img/x.jpg")
const video = 'https://video.twimg.com/ext_tw_video/123/pu/pl/foo.m3u8?tag=12'
page.performance = {getEntriesByType: () => [
  {name: video}, {name: video.replace('/123/', '/999/')}, {name: 'https://unrelated.example/foo'},
  {name: 'https://x.com/i/flow/login'}
]}
assert.deepEqual([...scan().media[1].streams], [video])
page.location.pathname = "/i/flow/login"
assert.equal(scan(), null)
page.location.pathname = "/alice/status/42"
page.location.origin = "https://unrelated.example"
assert.equal(scan(), null)
page.location.origin = "https://x.com"
document.body.innerHTML = post(stamp.replace("42", "41") + photo)
assert.equal(scan(), null)
document.body.innerHTML = post(stamp + '<p>Not available</p>')
assert.equal(scan().media.length, 0)
// The cases below extend the original status and visibility checks.

// The status detail view may have an unlinked timestamp, or a quoted timestamp first.
const quoted = '<div data-testid="quoteTweet">' + stamp.replace('42','51') + movie + '</div>'
const url = 'https://pbs.twimg.com/media/one.jpg'
const thumb = 'https://pbs.twimg.com/ext_tw_video_thumb/123/pu/img/x.jpg'
const direct = 'https://video.twimg.com/ext_tw_video/123/pu/vid/avc1/640x360/foo.mp4?tag=1'
const cases = []
const check = (name, body, expected) => {
  document.body.innerHTML = body
  for (const v of document.querySelectorAll('video')) v.poster = v.getAttribute('poster') || ''
  const actual = scan()
  cases.push([name, actual?.media?.map(m => m.type).join(',') ?? 'none', expected])
  return actual
}
check('quoted time before own permalink', post(quoted + stamp + photo), 'photo')
check('linked photo, no timestamp anchor', post('<time></time>' + photo), 'photo')
check('matching permalink after warning is dismissed', post(stamp + '<div style="filter:blur(0px)">' + photo + '</div>'), 'photo')
check('explicit status media inside role link', post(stamp + '<div role="link">' + photo + '</div>'), 'photo')
check('siblings with newer tweet container', '<div data-testid="tweet">' + stamp + photo + '</div>', 'photo')
check('unrelated quote alone', post(stamp + quoted), '')
check('wrong timestamp', post(stamp.replace('42','43') + photo), 'none')
check('still blurred', post(stamp + '<div style="filter:blur(12px)">' + photo + '</div>'), '')
check('nested reply', post(stamp + post(stamp.replace('42','41') + movie)), '')
check('unrelated video in another role link', post(stamp + '<div role="link">' + movie + '</div>'), '')
const posterOnly = '<div data-testid="videoComponent"><img src="' + thumb + '"></div>'
check('poster without player tag', post(stamp + posterOnly), 'video')
const mixed = post(stamp + photo + '<div data-testid="videoComponent"><img src="' + thumb +
  '"><div data-testid="videoPlayer"><video src="blob:opaque"></video></div></div>')
page.performance = {getEntriesByType: () => [{name: direct}, {name: direct.replace('/123/', '/45/')}]}
const clip = check('one video in nested wrappers', mixed, 'photo,video')
const warnings = check('unconfirmed warning', post(stamp + '<div data-testid="sensitiveMediaWarning"><button>Show</button></div>' + photo), '')
const analysis = '<a aria-label="Views" href="/alice/status/42/analytics"></a>'
check('exact views permalink on the detail page', post('<time></time>' + analysis + movie), 'video')
check('other post views permalink', post(analysis.replace('42','55') + movie), 'none')
check('no media from inline post links', post('<div data-testid="tweetText">' + analysis + '</div>' + movie), 'none')
check('playable video with a source child', post(stamp + '<video><source src="' + direct + '"></video>'), 'video')
assert.equal(scan().media[0].url, direct)
const thumbOnly = '<div data-testid="tweetPhoto"><img src="' + thumb + '"></div>'
check('poster without a video tag in the media slot', post(stamp + thumbOnly), 'video')
check('foreign post and nested hidden media', post(stamp + '<div hidden>' + thumbOnly + '</div>'), '')
check('thumb and video in a single player', post(stamp + '<div data-testid="tweetPhoto"><img src="' +
    thumb + '"><div data-testid="videoPlayer"><video src="blob:abc"></video></div></div>'), 'video')
assert.equal(scan().media[0].thumbnail_url, thumb)
check('two real media, one duplicate prefetch element', post(stamp + photo + photo + movie), 'photo,video')
const beforeShow = check('warning over self link, unlinked time', post('<time>Today</time>' +
  '<div data-testid="sensitiveMediaWarning"><button>Show</button></div>' +
  '<div role="link" style="filter:blur(10px)">' + photo + '</div>'), '')
assert.equal(beforeShow?.state, 'warning')
check('confirmation over self link, unlinked time', post('<time>Today</time>' +
  '<div role="link" style="filter:blur(0px)">' + photo + '</div>'), 'photo')
const cssPhoto = '<div data-testid="tweetPhoto"><div style="background-image:url(https://pbs.twimg.com/media/css?format=jpg)"></div></div>'
check('visible image background', post(stamp + cssPhoto), 'photo')
check('blurred image background', post(stamp + '<div style="filter:blur(15px)">' + cssPhoto + '</div>'), '')
check('not a tweet image', post(stamp + cssPhoto.replace('tweetPhoto','profileBanner')), '')
check('unlinked time with separate self permalink', post('<a href="/alice/status/42">Today</a>' + movie), 'video')
const warningButton = check('localized Show button over image', post(stamp + '<div role="button">보기</div>' + photo), '')
assert.equal(warningButton?.state, 'warning')
check('other actions do not hide the image', post(stamp + '<div role="button">답글 보기</div>' + photo), 'photo')
const broken = cases.filter(([,actual,expected]) => actual !== expected)
assert.deepEqual(broken, [])
assert.equal(warnings.state, 'warning')
assert.deepEqual([...clip.media[1].streams], [direct])
console.log('Session media regression cases passed:', cases.length)
