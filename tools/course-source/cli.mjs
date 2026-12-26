#!/usr/bin/env node
import {createServer as createHttpServer} from 'node:http';
import {createServer as createHttpsServer} from 'node:https';
import {createConnection} from 'node:net';
import {copyFile, mkdir, readFile, writeFile} from 'node:fs/promises';
import {basename, extname, join, resolve} from 'node:path';
import {
  IMAGE_FILE_RE, TOOL_DIR, checkSite, exists, fail, htmlTitle, identifier,
  lessonFile, listArg, makeCert, mimeFor, parseArgs, printJson, publicCatalog,
  readCatalog, safeJoin, slug, writeCatalog
} from './lib.mjs';

const HELP = `小小课堂课件源工具

  node tools/course-source/cli.mjs init --out course-site
  node tools/course-source/cli.mjs add --root course-site --html 课件.html --title 第一课
  node tools/course-source/cli.mjs check --root course-site
  node tools/course-source/cli.mjs cert --root course-site --san 127.0.0.1 --san localhost
  node tools/course-source/cli.mjs serve --root course-site --https --host 127.0.0.1 --port 18443
  node tools/course-source/cli.mjs serve --root course-site --http --host 127.0.0.1 --port 18080
  node tools/course-source/cli.mjs verify --origin https://127.0.0.1:18443 --insecure
`;

const args = parseArgs(process.argv.slice(2));
const command = args._[0];

try {
  if (!command || command === 'help' || args.help) {
    process.stdout.write(HELP);
  } else if (command === 'init') await init();
  else if (command === 'add') await add();
  else if (command === 'check') await check();
  else if (command === 'cert') await cert();
  else if (command === 'serve') await serve();
  else if (command === 'verify') await verify();
  else fail('未知命令: ' + command + '\n\n' + HELP);
} catch (error) {
  fail(error.message || String(error));
}

function rootDir() {
  return resolve(args.root || args.out || 'course-site');
}

async function init() {
  const root = resolve(args.out || 'course-site');
  if (await exists(join(root, 'catalog.json')) && !args.force) {
    fail(root + ' 已有 catalog.json。如需重建请加 --force');
  }
  await mkdir(join(root, 'lessons'), {recursive: true});
  await mkdir(join(root, 'images'), {recursive: true});
  await mkdir(join(root, 'certs'), {recursive: true});
  await copyFile(join(TOOL_DIR, 'demo.html'), join(root, 'lessons', 'demo.html'));
  await writeCatalog(root, {
    courses: [{
      code: 'demo',
      title: args['course-title'] || '课件源连通测试',
      subject: args.subject || '入门',
      description: '用于确认电视可以读取本站目录并下载课件。',
      published: true,
      lessons: [{
        code: 'demo',
        title: '连通测试',
        description: '打开后可用左右键翻页。',
        pageCount: 2,
        revision: 1,
        file: 'lessons/demo.html'
      }]
    }]
  });
  printJson({ok: true, root, next: 'check'});
}

async function add() {
  const root = rootDir();
  const htmlPath = args.html;
  if (!htmlPath) fail('请用 --html 指定课件文件');
  const html = await readFile(resolve(htmlPath), 'utf8');
  const catalog = await exists(join(root, 'catalog.json')) ? await readCatalog(root) : {courses: []};
  const courseCode = slug(args.course || args['course-code'] || 'course', 'course');
  let course = catalog.courses.find(item => (item.code || item.id) === courseCode);
  if (!course) {
    course = {
      code: courseCode,
      title: args['course-title'] || args.course || '未命名课程',
      subject: args.subject || '综合',
      description: args['course-description'] || '',
      published: true,
      lessons: []
    };
    catalog.courses.push(course);
  } else {
    if (args['course-title']) course.title = args['course-title'];
    if (args.subject) course.subject = args.subject;
    if (args['course-description']) course.description = args['course-description'];
  }
  const fallback = 'lesson' + (course.lessons.length + 1);
  const lessonCode = slug(args.code || basename(htmlPath, extname(htmlPath)), fallback);
  if (!/^[a-zA-Z0-9_-]{1,100}$/.test(lessonCode)) fail('课件编号无效');
  await mkdir(join(root, 'lessons'), {recursive: true});
  const file = 'lessons/' + lessonCode + '.html';
  await writeFile(safeJoin(root, file), html);
  const index = course.lessons.findIndex(item => (item.code || item.id) === lessonCode);
  const previous = index >= 0 ? course.lessons[index] : {};
  const lesson = {
    ...previous,
    code: lessonCode,
    title: args.title || previous.title || htmlTitle(html, lessonCode),
    subtitle: args.subtitle ?? previous.subtitle ?? '',
    description: args.description ?? previous.description ?? '',
    pageCount: args.pages ? Number(args.pages) : (previous.pageCount || 0),
    revision: index >= 0 ? Number(previous.revision || 0) + 1 : 1,
    file
  };
  if (args.cover) lesson.cover = await saveImage(root, args.cover);
  if (args.hero) lesson.hero = await saveImage(root, args.hero);
  if (index >= 0) course.lessons[index] = lesson;
  else course.lessons.push(lesson);
  if (args['course-cover']) course.cover = await saveImage(root, args['course-cover']);
  await writeCatalog(root, catalog);
  const report = await checkSite(root);
  printJson({ok: report.ok, root, course: courseCode, lesson: lessonCode, revision: lesson.revision, issues: report.issues});
  if (!report.ok) process.exit(1);
}

async function saveImage(root, source) {
  const name = basename(source);
  if (!IMAGE_FILE_RE.test(name)) fail('图片文件名只能包含字母、数字、_、-，扩展名为 png/jpg/jpeg/webp/gif: ' + name);
  await mkdir(join(root, 'images'), {recursive: true});
  await copyFile(resolve(source), join(root, 'images', name));
  return '/images/' + name;
}

async function check() {
  const report = await checkSite(rootDir());
  printJson(report);
  if (!report.ok) process.exit(1);
}

async function cert() {
  const root = rootDir();
  const hosts = listArg(args.san);
  const made = await makeCert({outDir: join(root, 'certs'), hosts});
  printJson({ok: true, ...made});
}

async function serve() {
  const root = rootDir();
  const report = await checkSite(root);
  if (!report.ok) {
    printJson(report);
    process.exit(1);
  }
  const https = Boolean(args.https) || (!args.http && await exists(join(root, 'certs', 'server.crt')));
  const port = Number(args.port || (https ? 18443 : 18080));
  const host = args.host || '127.0.0.1';
  if (await portOpen(host, port)) {
    fail('端口 ' + port + ' 已被占用。先确认占用进程；若已是可用课件源，直接 verify。未经用户同意不要结束现有服务。');
  }
  const handler = (req, res) => handle(root, req, res);
  const server = https
    ? createHttpsServer({
      key: await readFile(args.key || join(root, 'certs', 'server.key')),
      cert: await readFile(args.cert || join(root, 'certs', 'server.crt'))
    }, handler)
    : createHttpServer(handler);
  await new Promise((resolveListen, reject) => {
    server.once('error', reject);
    server.listen(port, host, resolveListen);
  });
  const origin = (https ? 'https://' : 'http://') + (host === '0.0.0.0' ? '127.0.0.1' : host) + ':' + port;
  printJson({ok: true, origin, root, https, port, host});
}

function portOpen(host, port) {
  const target = host === '0.0.0.0' ? '127.0.0.1' : host;
  return new Promise(resolve => {
    const socket = createConnection({host: target, port});
    socket.setTimeout(800);
    const done = value => {
      socket.removeAllListeners();
      socket.destroy();
      resolve(value);
    };
    socket.on('connect', () => done(true));
    socket.on('timeout', () => done(false));
    socket.on('error', () => done(false));
  });
}

async function handle(root, req, res) {
  const send = (status, type, body) => {
    res.writeHead(status, {'Content-Type': type, 'Cache-Control': 'no-store'});
    res.end(body);
  };
  try {
    if (req.method !== 'GET' && req.method !== 'HEAD') {
      return send(405, 'text/plain; charset=utf-8', 'Method Not Allowed');
    }
    const url = new URL(req.url, 'https://course.local');
    if (url.pathname === '/api/courses') {
      const catalog = publicCatalog(await readCatalog(root));
      return send(200, 'application/json; charset=utf-8', req.method === 'HEAD' ? '' : JSON.stringify(catalog));
    }
    const lesson = url.pathname.match(/^\/api\/courses\/([A-Za-z0-9_-]{1,100})\/lessons\/([A-Za-z0-9_-]{1,100})$/);
    if (lesson) {
      const catalog = await readCatalog(root);
      const course = catalog.courses.find(item => identifier(item, '课程') === lesson[1] && item.published !== false);
      const item = course?.lessons.find(entry => identifier(entry, '课件') === lesson[2]);
      if (!item) return send(404, 'text/plain; charset=utf-8', 'Not Found');
      const html = await readFile(safeJoin(root, lessonFile(item)));
      return send(200, 'text/html; charset=utf-8', req.method === 'HEAD' ? '' : html);
    }
    const image = url.pathname.match(/^\/images\/([A-Za-z0-9_-]+\.(?:png|jpe?g|webp|gif))$/i);
    if (image) {
      const bytes = await readFile(safeJoin(root, join('images', image[1])));
      return send(200, mimeFor(image[1]), req.method === 'HEAD' ? '' : bytes);
    }
    send(404, 'text/plain; charset=utf-8', 'Not Found');
  } catch {
    send(404, 'text/plain; charset=utf-8', 'Not Found');
  }
}

async function verify() {
  const origin = String(args.origin || '').replace(/\/$/, '');
  if (!/^https:\/\/[^/]+$/.test(origin) && !/^http:\/\/[^/]+$/.test(origin)) {
    fail('请用 --origin 提供站点根地址，例如 https://127.0.0.1:18443');
  }
  if (args.insecure) process.env.NODE_TLS_REJECT_UNAUTHORIZED = '0';
  const issues = [];
  const catalogRes = await fetch(origin + '/api/courses', {redirect: 'manual'});
  if (catalogRes.status >= 300 && catalogRes.status < 400) issues.push('目录请求发生了重定向');
  if (!catalogRes.ok) issues.push('目录请求失败，状态 ' + catalogRes.status);
  const catalog = catalogRes.ok ? await catalogRes.json() : {courses: []};
  if (!Array.isArray(catalog.courses)) issues.push('目录缺少 courses 数组');
  let lessons = 0;
  for (const course of catalog.courses || []) {
    let courseId;
    try { courseId = identifier(course, '课程'); }
    catch (error) { issues.push(error.message); continue; }
    if (!course.title) issues.push(courseId + ' 缺少 title');
    if (course.published === false) continue;
    for (const lesson of course.lessons || []) {
      let lessonId;
      try { lessonId = identifier(lesson, '课件'); }
      catch (error) { issues.push(error.message); continue; }
      lessons++;
      const url = origin + '/api/courses/' + courseId + '/lessons/' + lessonId;
      const response = await fetch(url, {redirect: 'manual'});
      if (response.status >= 300 && response.status < 400) issues.push(url + ' 发生了重定向');
      if (!response.ok) {
        issues.push(url + ' 下载失败，状态 ' + response.status);
        continue;
      }
      const html = await response.text();
      const report = await checkSiteHtml(html, url);
      issues.push(...report);
      for (const field of ['cover', 'hero']) {
        if (lesson[field]) await verifyImage(origin, lesson[field], issues);
      }
    }
    if (course.cover) await verifyImage(origin, course.cover, issues);
  }
  const result = {ok: issues.length === 0, origin, courses: (catalog.courses || []).length, lessons, issues};
  printJson(result);
  if (!result.ok) process.exit(1);
}

async function checkSiteHtml(html, label) {
  const issues = [];
  if (!html.includes('<html') || !html.includes('id="stage"') || !html.includes('id="toolbar"') ||
      !html.includes('LessonPlayer.mount(') || !html.includes('</html>')) {
    issues.push(label + ' 不是兼容课件');
  }
  return issues;
}

async function verifyImage(origin, path, issues) {
  if (!path.startsWith('/images/')) {
    issues.push('图片路径无效: ' + path);
    return;
  }
  const response = await fetch(origin + path, {redirect: 'manual'});
  if (!response.ok) issues.push(path + ' 读取失败，状态 ' + response.status);
}
