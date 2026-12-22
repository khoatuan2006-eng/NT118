/* global window, document */
// Keep the invitation in the URL fragment so it is not part of the HTTP request.
function renderInvite() {
  const code = window.location.hash.slice(1).toUpperCase();
  const valid = /^[A-HJ-NP-Z2-9]{6}$/.test(code);
  document.getElementById('invite').hidden = !valid;
  document.getElementById('invalid').hidden = valid;
  document.getElementById('code').textContent = valid ? code : '';
  const open = document.getElementById('open');
  if (valid) open.href = 'notecraft://join/' + code;
  else open.removeAttribute('href');
}
window.addEventListener('hashchange', renderInvite);
renderInvite();
