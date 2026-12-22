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
console.log("Visible post tests passed")
