import {generateKeyPairSync,createPublicKey,sign} from 'node:crypto'
import {existsSync,readFileSync,writeFileSync,mkdirSync,renameSync} from 'node:fs'
import {homedir} from 'node:os'
import {join} from 'node:path'
import {fileURLToPath} from 'node:url'

process.chdir(fileURLToPath(new URL('.',import.meta.url)))
const privateDir = join(homedir(),'.portkit-signing')
const privatePath = join(privateDir,'release.pem')
const publicPath = '../PortKitMonitor/src/main/resources/release.pub'
const [version,notes] = process.argv.slice(2)
const publicText = key => key.export({type:'spki',format:'der'}).toString('base64')
if(version === '--init') {
  if(existsSync(publicPath) || existsSync(privatePath)) throw Error('Existing signing identity. Refusing to replace it.')
  mkdirSync(privateDir,{recursive:true,mode:0o700})
  const pair=generateKeyPairSync('ed25519')
  writeFileSync(privatePath,pair.privateKey.export({type:'pkcs8',format:'pem'}),{flag:'wx',mode:0o600})
  writeFileSync(publicPath,publicText(pair.publicKey),{flag:'wx'})
  console.log('Created release identity. Back up the private key securely outside the project.')
  process.exit(0)
}
if(!/^(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})$/.test(version) || !notes?.trim() || notes.length>2000)
  throw Error('Use a major.minor.patch version and 1–2000 characters of release notes.')
const privateKey = readFileSync(privatePath)
if(publicText(createPublicKey(privateKey)) !== readFileSync(publicPath,'utf8').trim()) throw Error('Wrong release key.')
const monitor=readFileSync('cache/monitor-1.0.jar')
const cli=readFileSync('../PortKit/build/portkit.jar')
const meta=Buffer.from(JSON.stringify({format:1,version,notes,monitorBytes:monitor.length}))
const size=Buffer.alloc(4)
size.writeUInt32BE(meta.length)
const body=Buffer.concat([size,meta,monitor,cli])
if(body.length+64>64*1024*1024) throw Error('Update exceeds 64 MiB')
const filename='dist/PortKit-'+version+'.portkit'
mkdirSync('dist',{recursive:true})
if(existsSync(filename)) throw Error('This release already exists. Choose a new version.')
writeFileSync(filename+'.part',Buffer.concat([sign(null,body,privateKey),body]),{flag:'wx'})
renameSync(filename+'.part',filename)
console.log('Signed '+filename)
