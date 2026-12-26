import {spawnSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {access, mkdir, readFile, writeFile} from 'node:fs/promises';
import {dirname, extname, isAbsolute, join, relative, resolve, sep} from 'node:path';
import {fileURLToPath} from 'node:url';

export const TOOL_DIR = dirname(fileURLToPath(import.meta.url));
export const ID_RE = /^[a-zA-Z0-9_-]{1,100}$/;
export const IMAGE_RE = /^\/images\/[a-zA-Z0-9_-]+\.(?:png|jpe?g|webp|gif)$/i;
export const IMAGE_FILE_RE = /^[a-zA-Z0-9_-]+\.(?:png|jpe?g|webp|gif)$/i;
export const CATALOG_LIMIT = 8 * 1024 * 1024;
export const LESSON_LIMIT = 20 * 1024 * 1024;
export const IMAGE_LIMIT = 1024 * 1024;
export const IMAGE_TYPES = {
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.webp': 'image/webp',
  '.gif': 'image/gif'
};

export function parseArgs(argv) {
  const args = {_: []};
  for (let i = 0; i < argv.length; i++) {
    const token = argv[i];
    if (token === '--') {
      args._.push(...argv.slice(i + 1));
      break;
    }
    if (!token.startsWith('--')) {
      args._.push(token);
      continue;
    }
    const key = token.slice(2);
    const next = argv[i + 1];
    if (next == null || next.startsWith('--')) {
      args[key] = true;
      continue;
    }
    if (args[key] == null) args[key] = next;
    else args[key] = [].concat(args[key], next);
    i++;
  }
  return args;
}

export function listArg(value) {
  if (value == null || value === true) return [];
  return [].concat(value);
}

export async function exists(path) {
  try {
    await access(path);
    return true;
  } catch {
    return false;
  }
}

export function fail(message, code = 1) {
  console.error(message);
  process.exit(code);
}

export function printJson(value) {
  process.stdout.write(JSON.stringify(value, null, 2) + '\n');
}

export function safeJoin(root, rel) {
  const base = resolve(root);
  const target = resolve(base, rel);
  const gap = relative(base, target);
  if (!gap || gap.startsWith('..') || isAbsolute(gap)) {
    throw new Error('路径超出课件源目录: ' + rel);
  }
  return target;
}

export function isPlayerDocument(text) {
  return text.includes('<html') && text.includes('id="stage"') &&
    text.includes('id="toolbar"') && text.includes('LessonPlayer.mount(') &&
    text.includes('</html>');
}

export function identifier(item, kind) {
  const id = String(item?.code || item?.id || '').trim();
  if (!ID_RE.test(id)) throw new Error(kind + '编号无效');
  return id;
}

export function slug(value, fallback) {
  const text = String(value || '')
    .normalize('NFKD')
    .replace(/[^\w-]+/g, '-')
    .replace(/-+/g, '-')
    .replace(/^-|-$/g, '')
    .slice(0, 100);
  return ID_RE.test(text) ? text : fallback;
}

export function htmlTitle(html, fallback) {
  const title = html.match(/<title\b[^>]*>([^<]{1,200})<\/title>/i)?.[1].trim();
  return title || fallback;
}

export function lessonFile(lesson) {
  return lesson.file || ('lessons/' + identifier(lesson, '课件') + '.html');
}

export async function readCatalog(root) {
  const path = join(root, 'catalog.json');
  const raw = await readFile(path, 'utf8');
  if (Buffer.byteLength(raw) > CATALOG_LIMIT) throw new Error('目录超过 8 MiB');
  const data = JSON.parse(raw);
  if (!data || !Array.isArray(data.courses)) throw new Error('catalog.json 必须包含 courses 数组');
  return data;
}

export async function writeCatalog(root, catalog) {
  await mkdir(root, {recursive: true});
  await writeFile(join(root, 'catalog.json'), JSON.stringify(catalog, null, 2) + '\n');
}

export function publicCatalog(catalog) {
  return {
    courses: catalog.courses.map(course => ({
      code: course.code,
      id: course.id,
      title: course.title,
      subject: course.subject,
      stage: course.stage,
      description: course.description,
      cover: course.cover,
      published: course.published,
      lessons: (course.lessons || []).map(lesson => ({
        code: lesson.code,
        id: lesson.id,
        title: lesson.title,
        subtitle: lesson.subtitle,
        description: lesson.description,
        pageCount: lesson.pageCount,
        revision: lesson.revision,
        cover: lesson.cover,
        hero: lesson.hero
      }))
    }))
  };
}

export async function inspectLessonHtml(html, label) {
  const issues = [];
  const bytes = Buffer.byteLength(html);
  if (bytes > LESSON_LIMIT) issues.push(label + ' 超过 20 MiB');
  if (!isPlayerDocument(html)) {
    issues.push(label + ' 不是兼容课件，需包含 <html、id="stage"、id="toolbar"、LessonPlayer.mount( 和 </html>');
  }
  return issues;
}

export async function checkSite(root) {
  const issues = [];
  const catalog = await readCatalog(root);
  const seenCourses = new Set();
  for (const [index, course] of catalog.courses.entries()) {
    const label = '课程[' + index + ']';
    let courseId;
    try {
      courseId = identifier(course, '课程');
    } catch (error) {
      issues.push(label + ' ' + error.message);
      continue;
    }
    if (seenCourses.has(courseId)) issues.push(label + ' 编号重复: ' + courseId);
    seenCourses.add(courseId);
    if (!String(course.title || '').trim()) issues.push(label + ' 缺少 title');
    if (!Array.isArray(course.lessons) || course.lessons.length === 0) {
      issues.push(label + ' 至少需要一课');
      continue;
    }
    if (course.cover && !IMAGE_RE.test(course.cover)) issues.push(label + ' 封面路径无效: ' + course.cover);
    if (course.cover) await checkImage(root, course.cover, issues);
    const seenLessons = new Set();
    for (const [lessonIndex, lesson] of course.lessons.entries()) {
      const lessonLabel = label + '.课件[' + lessonIndex + ']';
      let lessonId;
      try {
        lessonId = identifier(lesson, '课件');
      } catch (error) {
        issues.push(lessonLabel + ' ' + error.message);
        continue;
      }
      if (seenLessons.has(lessonId)) issues.push(lessonLabel + ' 编号重复: ' + lessonId);
      seenLessons.add(lessonId);
      if (!String(lesson.title || '').trim()) issues.push(lessonLabel + ' 缺少 title');
      for (const field of ['cover', 'hero']) {
        if (lesson[field] && !IMAGE_RE.test(lesson[field])) {
          issues.push(lessonLabel + ' ' + field + ' 路径无效: ' + lesson[field]);
        }
        if (lesson[field]) await checkImage(root, lesson[field], issues);
      }
      const file = lessonFile(lesson);
      try {
        const html = await readFile(safeJoin(root, file), 'utf8');
        issues.push(...await inspectLessonHtml(html, lessonLabel + ' ' + file));
      } catch {
        issues.push(lessonLabel + ' 找不到课件文件 ' + file);
      }
    }
  }
  const body = JSON.stringify(publicCatalog(catalog));
  if (Buffer.byteLength(body) > CATALOG_LIMIT) issues.push('公开目录超过 8 MiB');
  return {ok: issues.length === 0, issues, courses: catalog.courses.length};
}

async function checkImage(root, cover, issues) {
  const name = cover.slice('/images/'.length);
  if (!IMAGE_FILE_RE.test(name)) {
    issues.push('图片文件名无效: ' + cover);
    return;
  }
  try {
    const bytes = await readFile(safeJoin(root, join('images', name)));
    if (bytes.length > IMAGE_LIMIT) issues.push(cover + ' 超过 1 MiB');
  } catch {
    issues.push('找不到图片 ' + cover);
  }
}

export function findOpenssl() {
  const candidates = [
    'openssl',
    'C:\\Program Files\\Git\\usr\\bin\\openssl.exe',
    'C:\\Program Files\\OpenSSL-Win64\\bin\\openssl.exe'
  ];
  for (const command of candidates) {
    const result = spawnSync(command, ['version'], {encoding: 'utf8'});
    if (result.status === 0) return command;
  }
  return null;
}

export function sanList(hosts) {
  const items = [];
  for (const host of hosts) {
    const value = String(host).trim();
    if (!value) continue;
    if (/^\d{1,3}(?:\.\d{1,3}){3}$/.test(value) || value.includes(':')) items.push('IP:' + value);
    else items.push('DNS:' + value);
  }
  return [...new Set(items)];
}

export async function makeCert({outDir, hosts}) {
  const openssl = findOpenssl();
  if (!openssl) throw new Error('未找到 openssl。请安装 Git for Windows 或 OpenSSL 后重试。');
  await mkdir(outDir, {recursive: true});
  const key = join(outDir, 'server.key');
  const cert = join(outDir, 'server.crt');
  const names = sanList(hosts.length ? hosts : ['localhost', '127.0.0.1']);
  const result = spawnSync(openssl, [
    'req', '-x509', '-newkey', 'rsa:2048', '-sha256', '-days', '825', '-nodes',
    '-keyout', key, '-out', cert, '-subj', '/CN=' + (hosts[0] || 'localhost'),
    '-addext', 'subjectAltName=' + names.join(',')
  ], {encoding: 'utf8'});
  if (result.status !== 0) {
    throw new Error((result.stderr || result.stdout || 'openssl 生成证书失败').trim());
  }
  return {key, cert, san: names};
}

export function mimeFor(file) {
  return IMAGE_TYPES[extname(file).toLowerCase()] || 'application/octet-stream';
}

export function sha256File(buffer) {
  return createHash('sha256').update(buffer).digest('hex');
}

export {sep};
