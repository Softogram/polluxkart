/**
 * The test environment has no showModal. In a browser it also keeps the focus inside, so that is tested there.
 * import '@/test/dialog'
 */
HTMLDialogElement.prototype.showModal = function () {
  this.open = true
}
HTMLDialogElement.prototype.close = function () {
  this.open = false
}
