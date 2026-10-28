const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '..');
const t = JSON.parse(fs.readFileSync(path.join(__dirname, 'tokens.json'), 'utf8'));
const header = '// Generated from design/tokens.json. Run node design/generate-tokens.cjs.\n';
const lines = object => Object.entries(object);
const kotlin = header + `package app.melo.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object MeloSpace {
${lines(t.space).map(([k,v]) => `    val ${k} = ${v}.dp`).join('\n')}
    fun grid(units: Float) = unit * units
    fun grid(units: Int) = unit * units
}

object MeloDuration {
${lines(t.motion).map(([k,v]) => `    const val ${k} = ${v}`).join('\n')}
}

object MeloEasing {
${lines(t.easings).map(([k,v]) => `    val ${k} = CubicBezierEasing(${v.map(x => x+'f').join(', ')})`).join('\n')}
}

internal object GeneratedDesign {
    fun palette(mode: app.melo.data.ThemeMode): MeloPalette = when (mode) {
${lines(t.themes).map(([name,c]) => `        app.melo.data.ThemeMode.${name.toUpperCase()} -> MeloPalette(
${lines(c).filter(([k]) => !['line','focus'].includes(k)).map(([k,v]) => `            ${k} = Color(0xFF${v.slice(1)}),`).join('\n')}
            dark = ${name !== 'light'}, amoled = ${name === 'amoled'}, line = Color(0xFF${c.line.slice(1)}), focus = Color(0xFF${c.focus.slice(1)}))`).join('\n')}
    }
    val type = mapOf(
${lines(t.type).map(([k,v])=>`        "${k}" to floatArrayOf(${v.map(n=>`${n}f`).join(', ')})`).join(',\n')}
    )
    val weights = mapOf(${lines(t.weights).map(([k,v])=>`"${k}" to ${v}`).join(', ')})
}
`;
const css = `/* Generated from design/tokens.json. */
:root {
${lines(t.fonts).map(([k,v])=>`  --font-${k}: ${v};`).join('\n')}
${lines(t.themes).flatMap(([theme,c])=>lines(c).map(([k,v])=>`  --preview-${theme}-${k}: ${v};`)).join('\n')}
${lines(t.space).map(([k,v])=>`  --space-${k}: ${v}px;`).join('\n')}
${lines(t.motion).map(([k,v])=>`  --motion-${k}: ${v}${k==='staggerLimit'?'':'ms'};`).join('\n')}
${lines(t.easings).map(([k,v])=>`  --ease-${k}: cubic-bezier(${v.join(',')});`).join('\n')}
${lines(t.type).map(([k,v])=>`  --type-${k}: ${v[0]}px;\n  --leading-${k}: ${v[1]}px;\n  --tracking-${k}: ${v[2]}px;`).join('\n')}
${lines(t.weights).map(([k,v])=>`  --weight-${k}: ${v};`).join('\n')}
}
${lines(t.themes).map(([name,c])=>`${name==='light'?'.app, ':''}.theme-${name} {
${lines(c).map(([k,v])=>`  --${({background:'bg',text:'ink',card:'surface'})[k]||k}: ${v};`).join('\n')}
  --hover: color-mix(in srgb, var(--accent) 7%, transparent);
  color-scheme: ${name==='light'?'light':'dark'};
}`).join('\n')}
`;
const outputs = {
 'app/src/main/java/app/melo/ui/GeneratedTokens.kt': kotlin,
 'desktop/ui/src/tokens.css': css,
 'desktop/ui/src/tokens.js': header + 'export const designTokens = ' + JSON.stringify(t, null, 2) + ';\n'
};
for (const [name, content] of Object.entries(outputs)) {
 const target = path.join(root, name);
 if (process.argv.includes('--check')) {
   if (!fs.existsSync(target) || fs.readFileSync(target,'utf8') !== content) { console.error('Stale tokens: '+name); process.exitCode=1; }
 } else { fs.mkdirSync(path.dirname(target),{recursive:true}); fs.writeFileSync(target,content); }
}
