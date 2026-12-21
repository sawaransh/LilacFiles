// Regenerate with `node docs/showcase/tour.mjs` after updating the screenshots.
// GitHub serves the tour as an image, so each screenshot must be embedded.
import { readFileSync, writeFileSync } from 'node:fs';

const slides = [
  {
    title: ['Your files', 'at a glance.'],
    lines: ['Check free space, browse by type', 'or open a recent file from Home.'],
    screens: ['home', 'browse'],
    accent: '#E4CEFF',
    symbol: 'M4 20V10l8-7 8 7v10h-5v-7H9v7Z',
  },
  {
    title: ['Two folders,', 'one screen.'],
    lines: ['Drag a file to the other panel.', 'Choose whether to copy or move.'],
    screens: ['split', 'lightgrid'],
    accent: '#D7E7FF',
    symbol: 'M3 4h18v16H3ZM3 12h18',
  },
  {
    title: ['Keep your', 'favorite shot.'],
    lines: ['Hold a photo to keep it. Review', 'the rest before moving them to the Bin.'],
    screens: ['similar', 'duplicates'],
    accent: '#FFDBE6',
    symbol: 'M12 21 3 12C-2 5 7 0 12 7 17 0 26 5 21 12Z',
  },
  {
    title: ['Your tools,', 'in your order.'],
    lines: ['Drag to rearrange the floating bar.', 'Turn off tools you rarely use.'],
    screens: ['navigation', 'settings'],
    accent: '#D0EFDC',
    symbol: 'M3 7h4m6 0h8M3 17h9m6 0h3M13 7a3 3 0 1 0-6 0 3 3 0 1 0 6 0M18 17a3 3 0 1 0-6 0 3 3 0 1 0 6 0',
  },
];

function phone(name, x, y) {
  const file = new URL('../screenshots/' + name + '.png', import.meta.url);
  const data = readFileSync(file).toString('base64');
  return `<g transform="translate(${x} ${y})">
    <rect x="-8" y="-8" width="260" height="527" rx="38" fill="#120D1B" stroke="#A994BD" stroke-width="2"/>
    <image clip-path="url(#glass)" width="244" height="511" href="data:image/png;base64,${data}"/>
  </g>`;
}

const tour = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 660" role="img" aria-labelledby="title">
<title id="title">Lilac Files tour — Home, split view, photo cleanup and navigation settings</title>
<style>
  text{font-family:Inter,Arial,sans-serif}
  .slide{opacity:0}
  .first{opacity:1}
  @media (prefers-reduced-motion:no-preference){
    .slide{animation:tour 24s linear infinite}
  }
  @keyframes tour {
    0%,22%{opacity:1;transform:translateY(0)}
    24.9%{opacity:0;transform:translateY(-9px)}
    25%,97%{opacity:0;transform:translateY(9px)}
    100%{opacity:1;transform:translateY(0)}
  }
</style>
<defs>
  <clipPath id="edge"><rect width="1200" height="660" rx="48"/></clipPath>
  <clipPath id="glass"><rect width="244" height="511" rx="31"/></clipPath>
  <path id="petal" d="M-14-28Q-14-14-28-14C-250-14-368-136-368-334Q-368-368-334-368C-136-368-14-250-14-28"/>
</defs>
<g clip-path="url(#edge)">
  <rect width="1200" height="660" fill="#281B39"/>
  <g transform="translate(873 332) rotate(-14)" fill="#412958">
    <use href="#petal"/><use href="#petal" transform="rotate(90)"/>
    <use href="#petal" transform="rotate(180)"/><use href="#petal" transform="rotate(270)"/>
  </g>
  <g fill="none" stroke="#674C80" stroke-width="2">
    <path d="M-110 510Q120 470 202 744M-110 524Q110 484 188 744M-110 538Q100 498 174 744"/>
  </g>
  ${slides.map(({title, lines, screens, symbol, accent}, i) => `
  <g class="slide${i===0?' first':''}" style="animation-delay:${i===0?0:6*i-24}s">
    <g transform="translate(65 104)">
      <rect width="76" height="76" rx="27" fill="${accent}"/>
      <path transform="translate(18 18) scale(1.667)" d="${symbol}" stroke="#321352" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" fill="none"/>
      <text x="101" y="48" fill="${accent}" font-size="24" font-weight="600" letter-spacing="2">0${i+1} / 04</text>
      <text fill="#FCF8FF" font-weight="800" font-size="70" letter-spacing="-2">
        <tspan x="-3" y="174">${title[0]}</tspan><tspan x="-3" y="250" fill="${accent}">${title[1]}</tspan>
      </text>
      <text fill="#E3D9EB" font-size="28" letter-spacing="-.6">
        <tspan x="0" y="318">${lines[0]}</tspan><tspan x="0" y="359">${lines[1]}</tspan>
      </text>
      ${slides.map((_, j) => `<rect x="${j*52}" y="433" width="42" height="8" rx="4" fill="${i===j?accent:'#644F78'}"/>`).join('')}
    </g>
    ${phone(screens[0],608,47)}
    ${phone(screens[1],891,101)}
  </g>`).join('')}
</g>
</svg>\n`;

writeFileSync(new URL('tour.svg', import.meta.url), tour);
