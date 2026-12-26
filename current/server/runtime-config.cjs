'use strict';
const fs=require('node:fs'),path=require('node:path');
const project=path.resolve(__dirname,'..');
function load(file=process.env.LINGXI_CONFIG){
 let value={},base=project;
 if(file){const actual=path.resolve(file);if(fs.statSync(actual).size>16384)throw Error('configuration_too_large');value=JSON.parse(fs.readFileSync(actual,'utf8').replace(/^\uFEFF/,''));base=path.dirname(actual);}
 const allowed=['schemaVersion','nodeExecutable','pythonExecutable','basePythonExecutable','modelRoot','runtimeRoot','localPort'];
 if(Object.keys(value).some(k=>!allowed.includes(k)))throw Error('unknown_configuration_field');
 if(value.schemaVersion!==undefined&&value.schemaVersion!==1)throw Error('configuration_version');
 const resolved=(key,fallback)=>value[key]?path.resolve(base,value[key]):fallback;
 const port=value.localPort??18092;if(!Number.isInteger(port)||port<1024||port>65535)throw Error('invalid_local_port');
 return {port,python:resolved('pythonExecutable',path.join(project,'voice/.venv',process.platform==='win32'?'Scripts/python.exe':'bin/python')),modelRoot:resolved('modelRoot',path.join(project,'voice/models')),runtimeRoot:resolved('runtimeRoot',path.join(project,'server/.runtime'))};
}
module.exports={load};
