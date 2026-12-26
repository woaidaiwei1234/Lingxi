window.lingxiCharacter=window.lingxiCharacter??{id:'cyannyan',name:'灵犀',greeting:'回来啦？哼，我才没有一直等你……今天过得怎么样？',mood:'才不是在等你……只是刚好有空。',waiting:'别催啦，我有在认真想办法。',defaultExpression:'Tsundere'};
(async()=>{
  const $=id=>document.getElementById(id),status=$('model-status'),stage=$('character'),canvas=$('live-canvas'),picker=$('avatar-model');
  const buttons=[...document.querySelectorAll('[data-expression]')];
  let model=null,active=null,catalog=[],loadVersion=0,following=true,expression='Tsundere',demoEnd=0,manualUntil=0,autoTimer,caring=false,teaseCount=0;
  const start=performance.now();
  let inCall=false,imeOpen=false,callPhase='IDLE',callLevel=0,levelAt=0,mouth=0,lastMouthTime=0,loadedCount=0,frames=0,measureAt=performance.now(),measuredFps=0;
  let faceTargetX=0,faceTargetY=0,faceCurX=0,faceCurY=0;
  let gazeHintX=0,gazeHintY=0,gazeHintActive=false;
  let touchGazeX=0,touchGazeY=0,touchGazeActive=false,touchGazeTimer=0;
  let idleAct={type:'',start:0,duration:0,dir:1,nextAt:performance.now()+9000};
  let thinkingActive=false,drowsyActive=false,drowsyBlend=0,thinkBlend=0;
  let impulse={type:'',start:0,duration:0,dir:1};
  let impCur={x:0,y:0,z:0,bodyX:0,smile:0,cheek:0};
  let fitTarget=null,snapFit=true,fadeAlpha=1,lastBeforeUpdateAt=0,lastKickAt=0;
  let dragonPointer=0,dragonMouse=0,dragonReaction=null;
  const dragonActions={Tsundere:'blink',Angry:'key',Blushed:'tail',TsunShy:'ahoge',StarryEye:'mouse'};
  try{
    if(!window.PIXI?.live2d?.Live2DModel)throw Error('runtime unavailable');
    const app=new PIXI.Application({view:canvas,width:stage.clientWidth,height:stage.clientHeight,backgroundAlpha:0,antialias:true,resolution:Math.min(devicePixelRatio||1,2),autoDensity:true,powerPreference:'low-power'});
    // We handle gaze ourselves; Pixi's default touch interception prevents page scrolling.
    const interaction=app.renderer.plugins?.interaction;
    if(interaction){interaction.autoPreventDefault=false;interaction.removeEvents?.();}
    if(canvas.style){canvas.style.touchAction='pan-y pinch-zoom';canvas.style.msTouchAction='pan-y';}
    app.ticker.maxFPS=30;
    // Advance fade, layout damping, and model on the same capped ticker that draws it; never rely solely on beforeModelUpdate for alpha or stall recovery.
    app.ticker.add(()=>{
      if(!model)return;
      const dt=Math.min(.1,(app.ticker.deltaMS||33)/1000);
      if(fadeAlpha<1){
        fadeAlpha=Math.min(1,fadeAlpha+dt*4.8);
        model.alpha=fadeAlpha;
      }else if(model.alpha<1){
        model.alpha=1;
      }
      if(fitTarget&&!inCall){
        const k=1-Math.exp(-dt/.11);
        const nx=model.position.x+(fitTarget.x-model.position.x)*k;
        const ny=model.position.y+(fitTarget.y-model.position.y)*k;
        const ns=model.scale.x+(fitTarget.scale-model.scale.x)*k;
        if(Math.abs(fitTarget.x-nx)<0.35&&Math.abs(fitTarget.y-ny)<0.35&&Math.abs(fitTarget.scale-ns)<0.001){
          model.position.set(fitTarget.x,fitTarget.y);model.scale.set(fitTarget.scale);fitTarget=null;
        }else{
          model.position.set(nx,ny);model.scale.set(ns);
        }
      }
      model.update(app.ticker.deltaMS);
      const now=performance.now();
      if(model.visible&&model.alpha>0&&!document.hidden&&now-lastBeforeUpdateAt>450&&now-lastKickAt>450){
        lastKickAt=now;
        try{model.internalModel?.update?.(app.ticker.deltaMS||16,model.elapsedTime||now);}catch(e){if(typeof console!=='undefined'&&console.warn)console.warn('[lingxi] avatar kick failed',e);}
      }
    },null,PIXI.UPDATE_PRIORITY.HIGH);
    function fit(immediate){
      if(!model)return;
      const w=stage.clientWidth,h=stage.clientHeight;
      if(w<2||h<2)return;
      if(app.renderer.screen.width!==w||app.renderer.screen.height!==h)app.renderer.resize(w,h);
      const pose=window.lingxiFrame?.aim(w,h,model,active?.id,imeOpen);
      const nextScale=pose?pose.scale:Math.min(w*.9/model.lingxiWidth,h*.9/model.lingxiHeight);
      const nextX=pose?pose.x:w/2;
      const nextY=pose?pose.y:h/2;
      const reduced=matchMedia('(prefers-reduced-motion: reduce)').matches;
      if(immediate===true||snapFit||inCall||reduced){
        model.scale.set(nextScale);
        model.position.set(nextX,nextY);
        fitTarget=null;
        snapFit=false;
      }else{
        fitTarget={scale:nextScale,x:nextX,y:nextY};
      }
    }
    new ResizeObserver(()=>fit(false)).observe(stage);window.addEventListener('lingxi-avatar-zoom',()=>fit(false));window.addEventListener('lingxi-ime-change',e=>{imeOpen=!!(e.detail&&e.detail.open);requestAnimationFrame(()=>fit(false));});
    async function setExpression(name,manual=false){
      if(!model||!active)return;
      expression=name;
      if(active.kind==='dragon-desk'&&dragonActions[name]){
        dragonReaction={action:dragonActions[name],started:performance.now()};
      }
      try{
        const nativeName=active.expressionMap?.[name]??name;
        if(active.nativeExpressions&&nativeName!=='neutral')await model.expression(nativeName);
        else model.internalModel.motionManager.expressionManager?.resetExpression();
        if(manual)manualUntil=Date.now()+8000;
        buttons.forEach(b=>b.setAttribute('aria-pressed',String(b.dataset.expression===name)));
        status.textContent=active.name;
      }catch{status.textContent='表情暂时未能载入，请重试';}
    }
    function setParam(core,id,value){if(core.getParameterIndex?.(id)>=0)core.setParameterValueById(id,value);}
    function moodParams(core){
      if(active?.nativeExpressions)return;
      if(expression==='Tsundere'){setParam(core,'ParamAngleZ',-4);setParam(core,'ParamMouthForm',.12);}
      if(expression==='Angry'){setParam(core,'ParamBrowLY',-.5);setParam(core,'ParamBrowRY',-.5);setParam(core,'ParamBrowLAngle',-.5);setParam(core,'ParamBrowRAngle',-.5);setParam(core,'ParamMouthForm',-.6);}
      if(expression==='Blushed'){setParam(core,'ParamCheek',.8);setParam(core,'ParamAngleZ',5);setParam(core,'ParamMouthForm',.4);}
      if(expression==='TsunShy'||expression==='StarryEye'){setParam(core,'ParamMouthForm',.8);setParam(core,'ParamEyeLSmile',.65);setParam(core,'ParamEyeRSmile',.65);if(expression==='TsunShy')setParam(core,'ParamCheek',.3);}
    }
    let deskAct=null, deskNap=false, napBlend=0;
    function roomAction(name,dir=1){
      if(name==='wake'||name==='cancel'){
        deskNap=false;deskAct=null;
        if(name==='cancel')return;
      }
      if(inCall||!model||!active)return;
      if(name==='nap'){deskNap=true;deskAct=null;return;}
      const duration=name==='busy'?4700:name==='lean'?1300:name==='ready'?460:1800;
      deskAct={name,dir,start:performance.now(),duration};
      if(active.id==='deepseek-chan'){
        const motion={busy:'Selfie',invite:'BubbleGum',win:'SelfieQuick',welcome:'SelfieQuick'}[name];
        if(motion)Promise.resolve(model.motion(motion,0,2)).catch(()=>{});
      }
    }
    function deskPose(core,now,dt){
      const resting=deskNap&&!thinkingActive&&!touchGazeActive&&!inCall;
      napBlend+=((resting?1:0)-napBlend)*(1-Math.exp(-dt/(resting?.5:.12)));
      if(inCall||thinkingActive){deskAct=null;return;}
      const dragon=active?.kind==='dragon-desk', cat=active?.kind==='cat';
      if(napBlend>.012){
        const open=1-.95*napBlend;
        if(dragon)setParam(core,'ParamEyeROpen',open);
        else if(cat){
          setParam(core,active.parameters.eyeLeft,open);
          setParam(core,active.parameters.eyeRight,open);
        }else{
          setParam(core,'ParamEyeLOpen',open);setParam(core,'ParamEyeROpen',open);
          setParam(core,'ParamAngleY',-9*napBlend);setParam(core,'ParamAngleZ',6*napBlend);
        }
      }
      if(!deskAct)return;
      const {name,start,duration,dir}=deskAct;
      const p=(now-start)/duration;
      if(p>=1){deskAct=null;return;}
      const u=Math.sin(Math.PI*p), beat=Math.sin(4*Math.PI*p)*u;
      if(dragon){
        if(name==='busy'||name==='ready'){
          const tempo=(now-start)/1000;
          setParam(core,'ParamDragonKeyIndex',Math.max(0,Math.sin(tempo*21))*u);
          setParam(core,'ParamDragonMouseX',Math.sin(tempo*3)*.55*u);
        }else{
          setParam(core,'ParamDragonTailBase',beat*.85);
          setParam(core,'ParamDragonAhoge',Math.sin(6*Math.PI*p)*.65*u);
          if(name==='lean'||name==='lose'||name==='wake')setParam(core,'ParamEyeROpen',1-.78*u);
          else setParam(core,'ParamDragonMouseX',.66*beat);
        }
        return;
      }
      if(cat){
        const param=active.parameters;
        if(param.tail)setParam(core,param.tail,beat);
        if(param.angleZ)setParam(core,param.angleZ,dir*7*u);
        return;
      }
      if(active.id==='deepseek-chan'&&['busy','invite','welcome','win'].includes(name))return;
      if(name==='lean'){
        setParam(core,'ParamAngleZ',dir*8*u);setParam(core,'ParamAngleY',6*u);
        setParam(core,'ParamEyeLOpen',1-.7*u);setParam(core,'ParamEyeROpen',1-.7*u);
      }else if(name==='busy'){
        setParam(core,'ParamAngleY',-8*u);setParam(core,'ParamEyeBallX',.38*beat);
        setParam(core,'ParamEyeBallY',-.42*u);
      }else{
        const nod=name==='lose'?-9*u:name==='ready'?6*beat:5*u;
        setParam(core,'ParamAngleZ',name==='lose'?6*u:7*beat);
        setParam(core,'ParamAngleY',nod);setParam(core,'ParamBodyAngleX',3*beat);
      }
    }
    function moveDragon(core,t,now,dt){
      const progress=dragonReaction?(now-dragonReaction.started)/950:1;
      const action=progress<1?dragonReaction.action:'';
      const pulse=action?Math.sin(Math.PI*Math.max(0,progress)):0;
      const touchMouse=action==='mouse'?Math.sin(progress*Math.PI*3)*pulse*.85:0;
      const target=window.lingxiHandActive?faceTargetX*.65:touchGazeActive?touchGazeX*.75:gazeHintActive?gazeHintX*.55:dragonPointer;
      dragonMouse+=(target-dragonMouse)*(1-Math.exp(-dt/.14));
      const blinkTime=(t+.8)%4.6;
      const idleBlink=blinkTime<.21?Math.sin(Math.PI*blinkTime/.21):0;
      const blink=action==='blink'?Math.sin(Math.PI*Math.min(1,progress*2)):(drowsyActive?0.72:idleBlink);
      const typing=action==='key'?Math.max(0,Math.sin(progress*Math.PI*6))*pulse
        :((thinkingActive||(inCall&&callPhase==='THINKING'))?Math.max(0,Math.sin(t*19))*.62:0);
      setParam(core,'ParamEyeROpen',1-blink);
      setParam(core,'ParamDragonMouseX',Math.max(-1,Math.min(1,dragonMouse+touchMouse)));
      setParam(core,'ParamDragonKeyIndex',typing);
      setParam(core,'ParamDragonTailBase',Math.sin(t*(action==='tail'?5:1.7))*(.39+.61*(action==='tail'?pulse:0)));
      setParam(core,'ParamDragonAhoge',Math.sin(t*(action==='ahoge'?7:2.3))*(.29+.71*(action==='ahoge'?pulse:0)));
      setParam(core,'ParamBreath',.48+.44*Math.sin(t*1.75));
    }
    function bindMotion(instance,horizontalFollowScale){
      instance.internalModel.on('beforeModelUpdate',()=>{
        if(instance!==model)return;
        const t=(performance.now()-start)/1000,core=instance.internalModel.coreModel;
        const now=performance.now();lastBeforeUpdateAt=now;frames++;if(now-measureAt>2000){measuredFps=frames*1000/(now-measureAt);measureAt=now;frames=0;}
        const dt=Math.min(.1,(now-lastMouthTime)/1000||.033);lastMouthTime=now;
        const target=inCall&&callPhase==='SPEAKING'&&now-levelAt<180?Math.min(1,callLevel*4):0;mouth+=(target-mouth)*(1-Math.exp(-dt/(target>mouth?.04:.07)));
        if(inCall&&callPhase!=='SPEAKING')mouth=0;
        if(active?.kind==='dragon-desk'){moveDragon(core,t,now,dt);deskPose(core,now,dt);return;}
        const syncIds=instance.internalModel.motionManager?.lipSyncIds||[];
        const mouthIds=active?.parameters?.mouth?[active.parameters.mouth]:syncIds.length?syncIds:['ParamMouthOpenY','PARAM_MOUTH_OPEN_Y'];
        if(inCall&&callPhase==='LISTENING'){setParam(core,active?.parameters?.angleZ||'ParamAngleZ',Math.sin(t*.8)*1.5);setParam(core,'ParamAngleY',-2);}
        else if(inCall&&callPhase==='THINKING'){setParam(core,'ParamAngleX',5.5);setParam(core,'ParamAngleY',3.5);setParam(core,'ParamEyeBallX',.34);setParam(core,'ParamEyeBallY',.3);}
        else if(inCall&&callPhase==='SPEAKING'){setParam(core,'ParamAngleX',Math.sin(t*1.1)*2.4);}
        // Compute blended gaze target: hardware face-track > touch drag > typing hint > autonomous idle glance
        let idleX=0,idleY=0,idleZ=0,idleBlink=0;
        const canIdle=!inCall&&!window.lingxiHandActive&&!touchGazeActive&&!gazeHintActive&&!thinkingActive&&!drowsyActive&&!impulse.type;
        if(canIdle){
          if(!idleAct.type&&now>=idleAct.nextAt){
            const quiet=window.lingxiInteraction?.isQuiet?.();
            const role=active?.id;
            const kinds=quiet?['breathe','read']:role==='oliya'?['read','read','glance','breathe']:role==='deepseek-chan'?['glance','curious','read','breathe']:['glance','curious','breathe'];
            idleAct={type:kinds[Math.floor(Math.random()*kinds.length)],start:now,duration:2400+Math.random()*1200,dir:Math.random()<0.5?-1:1,nextAt:now+(quiet?30000:11000)+Math.random()*8000};
          }
          if(idleAct.type){
            const el=now-idleAct.start;
            if(el>=idleAct.duration){idleAct.type='';}
            else{
              const env=Math.sin((el/idleAct.duration)*Math.PI);
              if(idleAct.type==='read'){
                idleY=-0.28*env;
                idleX=Math.sin(el/idleAct.duration*Math.PI*3)*0.16*env;
                idleZ=idleAct.dir*1.5*env;
              }else if(idleAct.type==='glance'){idleX=idleAct.dir*0.42*env;idleY=0.14*env;idleZ=idleAct.dir*3.2*env;}
              else if(idleAct.type==='curious'){idleY=0.22*env;idleZ=idleAct.dir*5.5*env;}
              else if(idleAct.type==='breathe'){const b=Math.sin((el/idleAct.duration)*Math.PI*2);idleBlink=b>0.55?(b-0.55)/0.45*0.85:0;}
            }
          }
        }else if(idleAct.type){idleAct.type='';}
        const desiredGazeX=window.lingxiHandActive?faceTargetX:touchGazeActive?touchGazeX:gazeHintActive?gazeHintX:idleX;
        const desiredGazeY=window.lingxiHandActive?faceTargetY:touchGazeActive?touchGazeY:gazeHintActive?gazeHintY:idleY;
        if(active?.kind==='cat'){
          const p=active.parameters,catParam=(key,value)=>{if(p?.[key])setParam(core,p[key],value);};
          faceCurX+=(desiredGazeX-faceCurX)*0.16;faceCurY+=(desiredGazeY-faceCurY)*0.16;
          if(Math.abs(faceCurX)>0.01||Math.abs(faceCurY)>0.01){
            setParam(core,'PARAM_ANGLE_X',faceCurX*28);setParam(core,'ParamAngleX',faceCurX*28);
            setParam(core,'PARAM_ANGLE_Y',faceCurY*16);setParam(core,'ParamAngleY',faceCurY*16);
            setParam(core,'PARAM_BODY_ANGLE_X',faceCurX*9);setParam(core,'ParamBodyAngleX',faceCurX*9);
            setParam(core,'PARAM_EYE_BALL_X',faceCurX*0.95);setParam(core,'ParamEyeBallX',faceCurX*0.95);
            setParam(core,'PARAM_EYE_BALL_Y',faceCurY*0.7);setParam(core,'ParamEyeBallY',faceCurY*0.7);
          }
          if(impulse.type&&now-impulse.start>=impulse.duration)impulse.type='';
          catParam('breath',.5+.3*Math.sin(t*1.5));
          catParam('tail',Math.sin(t*(expression==='StarryEye'?3:1))*.5);
          catParam('tailAngry',expression==='Angry'?1:0);
          if(expression==='Angry'){catParam('earRight',-.7);catParam('earLeft',-.7);}
          if(expression==='Blushed'){catParam('angleZ',5);catParam('eyeLeft',.75);catParam('eyeRight',.75);}
          if(expression==='TsunShy'){catParam('eyeLeft',.12);catParam('eyeRight',.12);}
          deskPose(core,now,dt);
          const talking=stage.classList.contains('speaking')||performance.now()<demoEnd;
          catParam('mouth',inCall?mouth:talking?(typeof window.lingxiAudioLevel==='number'?Math.min(1,window.lingxiAudioLevel*4):.15+.6*Math.abs(Math.sin(t*11))):0);
          if(demoEnd&&performance.now()>=demoEnd){demoEnd=0;$('mouth-demo').textContent='试试说话嘴型';}
          return;
        }
        core.setParameterValueById('ParamBreath',.5+.35*Math.sin(t*(drowsyActive?.95:1.6)));core.addParameterValueById('ParamBodyAngleZ',Math.sin(t*.8)*1.4);
        faceCurX+=(desiredGazeX-faceCurX)*0.14;faceCurY+=(desiredGazeY-faceCurY)*0.14;
        thinkBlend+=((thinkingActive&&!inCall?1:0)-thinkBlend)*0.12;
        drowsyBlend+=((drowsyActive&&!inCall&&!thinkingActive?1:0)-drowsyBlend)*0.06;
        let impX=0,impY=0,impZ=0,impBodyX=0,impSmile=0,impCheek=0;
        if(impulse.type){
          const el=now-impulse.start;
          if(el>=impulse.duration){impulse.type='';}
          else{
            const p=el/impulse.duration;
            const env=Math.sin(p*Math.PI);
            if(impulse.type==='pat'){
              impZ=Math.sin(p*Math.PI*3)*7*env;
              impY=-4*env;
              impSmile=0.85*env;
              impCheek=0.65*env;
            }else if(impulse.type==='poke'){
              impX=impulse.dir*22*env;
              impZ=-impulse.dir*10*env;
              impBodyX=impulse.dir*7*env;
            }else if(impulse.type==='pokeAngry'){
              impX=Math.sin(p*Math.PI*5)*18*env+impulse.dir*10*env;
              impZ=-impulse.dir*11*env;
              impBodyX=impulse.dir*6*env;
            }else if(impulse.type==='shake'){
              impX=Math.sin(p*Math.PI*6)*26*env;
              impZ=Math.cos(p*Math.PI*6)*12*env;
              impBodyX=Math.sin(p*Math.PI*4)*8*env;
            }else if(impulse.type==='hug'){
              impY=-6*env;
              impZ=5*env;
              impSmile=0.7*env;
              impCheek=0.8*env;
            }
          }
        }
        const impRate=1-Math.exp(-dt/(impulse.type?.06:.14));
        impCur.x+=(impX-impCur.x)*impRate;
        impCur.y+=(impY-impCur.y)*impRate;
        impCur.z+=(impZ-impCur.z)*impRate;
        impCur.bodyX+=(impBodyX-impCur.bodyX)*impRate;
        impCur.smile+=(impSmile-impCur.smile)*impRate;
        impCur.cheek+=(impCheek-impCur.cheek)*impRate;
        const impActive=Math.abs(impCur.x)>0.08||Math.abs(impCur.y)>0.08||Math.abs(impCur.z)>0.08||impCur.smile>0.02||impCur.cheek>0.02;
        if(window.lingxiHandActive||touchGazeActive||gazeHintActive||Math.abs(faceCurX)>0.01||Math.abs(faceCurY)>0.01||Math.abs(idleZ)>0.05||thinkBlend>0.01||drowsyBlend>0.01||impActive){
          const turn=faceCurX*horizontalFollowScale;
          setParam(core,'ParamAngleX',turn*30+impCur.x+(thinkBlend*8));
          setParam(core,'ParamAngleY',faceCurY*16+impCur.y+(thinkBlend*5)-(drowsyBlend*10));
          setParam(core,'ParamAngleZ',turn*6+idleZ+impCur.z+(thinkBlend*(9+Math.sin(t*1.5)*2))+(drowsyBlend*Math.sin(t*.7)*4));
          setParam(core,'ParamBodyAngleX',turn*10+impCur.bodyX+(thinkBlend*3));
          setParam(core,'ParamEyeBallX',Math.max(-1,Math.min(1,faceCurX*0.95+(thinkBlend*0.42))));
          setParam(core,'ParamEyeBallY',Math.max(-1,Math.min(1,faceCurY*0.75+(thinkBlend*0.45)-(drowsyBlend*0.35))));
        }
        if(idleBlink>0.05&&drowsyBlend<=0.05){
          const open=Math.max(0.12,1-idleBlink);
          setParam(core,'ParamEyeLOpen',open);setParam(core,'ParamEyeROpen',open);
        }
        if(impCur.smile>0.02){setParam(core,'ParamEyeLSmile',impCur.smile);setParam(core,'ParamEyeRSmile',impCur.smile);}
        if(impCur.cheek>0.02){setParam(core,'ParamCheek',impCur.cheek);}
        if(drowsyBlend>0.05){
          const lid=Math.max(0.22,1-drowsyBlend*0.68);
          setParam(core,'ParamEyeLOpen',lid);
          setParam(core,'ParamEyeROpen',lid);
        }
        if(active?.nativeExpressions&&expression==='Tsundere')core.addParameterValueById('ParamAngleZ',-4+Math.sin(t*.6));
        if(!window.lingxiHandActive&&!inCall&&!impActive&&drowsyBlend<0.1){
          core.addParameterValueById('ParamAngleZ',Math.sin(t*.55)*1.4+Math.sin(t*.23)*0.9);
          core.addParameterValueById('ParamBodyAngleX',Math.sin(t*.42)*1.1);
        }
        moodParams(core);
        deskPose(core,now,dt);
        const talking=stage.classList.contains('speaking')||performance.now()<demoEnd;
        if(inCall)mouthIds.forEach(id=>setParam(core,id,mouth));else setParam(core,'ParamMouthOpenY',talking?(typeof window.lingxiAudioLevel==='number'?Math.min(1,window.lingxiAudioLevel*4):.15+.65*Math.abs(Math.sin(t*11)*Math.cos(t*3))):0);
        if(demoEnd&&performance.now()>=demoEnd){demoEnd=0;$('mouth-demo').textContent='试试说话嘴型';}
      });
    }
    async function switchModel(id){
      const entry=catalog.find(x=>x.id===id);if(!entry)return;
      const version=++loadVersion;
      if(active?.id===id){picker.value=id;status.textContent=entry.name;return;}
      const shortName=window.lingxiCharacters?.[entry.personaId||entry.id]?.name||entry.name;
      status.textContent='正在切换至 '+shortName+'…';stage.classList.add('is-switching');picker.setAttribute('aria-busy','true');
      let candidate;
      try{
        candidate=await PIXI.live2d.Live2DModel.from(entry.url,{autoInteract:false,autoUpdate:false});
        if(version!==loadVersion){candidate.destroy({children:true,texture:true,baseTexture:true});return;}
        const core=candidate.internalModel.coreModel;
        if(!core.getDrawableRenderOrders()&&core._model.getRenderOrders){
          // Core 5-r.5 moved render order to the model. This renderer handles drawable-only models.
          if(core._model.getRenderOrders().length!==core.getDrawableCount())throw Error('Offscreen layers require a newer renderer');
          core.getDrawableRenderOrders=()=>core._model.getRenderOrders();
        }
        if(entry.maskOnlyDrawables?.length){
          const maskOnly=new Set(entry.maskOnlyDrawables.map(id=>core.getDrawableIndex(id)));
          const isVisible=core.getDrawableDynamicFlagIsVisible;
          // Keep these drawables in the clipping pass and skip displaying them as artwork.
          core.getDrawableDynamicFlagIsVisible=function(index){
            return !maskOnly.has(index)&&isVisible.call(this,index);
          };
        }
        candidate.lingxiWidth=candidate.width;candidate.lingxiHeight=candidate.height;candidate.anchor.set(.5,.5);
        const reduced=matchMedia('(prefers-reduced-motion: reduce)').matches;
        // Cold boot starts at alpha=1; character switches start at 0.08 (>0 so Pixi never culls _render/internalModel.update).
        fadeAlpha=(reduced||loadedCount===0)?1:0.08;candidate.alpha=fadeAlpha;snapFit=true;
        const previous=model;model=candidate;active=entry;clearTimeout(autoTimer);manualUntil=0;teaseCount=0;
        deskAct=null;deskNap=false;napBlend=0;dragonPointer=dragonMouse=0;dragonReaction=null;lastBeforeUpdateAt=0;lastKickAt=0;
        window.lingxiCharacter=window.lingxiCharacters?.[entry.personaId||entry.id]||window.lingxiCharacter;
        app.stage.addChild(model);loadedCount++;fit(true);bindMotion(model,entry.horizontalFollowScale??1);
        try{model.internalModel?.update?.(16,model.elapsedTime||performance.now());}catch(e){if(typeof console!=='undefined'&&console.warn)console.warn('[lingxi] avatar init update failed',e);}
        const switchedModel=model;
        setTimeout(()=>{
          if(model!==switchedModel)return;
          if(model.alpha<0.99){fadeAlpha=1;model.alpha=1;}
          if(performance.now()-lastBeforeUpdateAt>600){try{model.internalModel?.update?.(16,model.elapsedTime||performance.now());}catch(e){}}
        },800);
        if(previous){app.stage.removeChild(previous);previous.destroy({children:true,texture:true,baseTexture:true});}
        canvas.hidden=false;stage.classList.add('loaded');picker.value=id;
        $('active-model-credit').textContent=entry.credit;
        $('avatar-heading').textContent='LIVE2D · '+entry.id.toUpperCase();
        $('avatar-model-note').textContent='角色音色随模型切换，可在“角色声音”中调整。';
        const labels=window.lingxiCharacter.expressionLabels;
        if(labels)buttons.forEach((button,index)=>{button.textContent=labels[index]||button.textContent;});
        for(const b of buttons)b.disabled=false;
        for(const key of ['look-toggle','mouth-demo','tease-cat'])$(key).disabled=false;
        $('mouth-demo').disabled=entry.kind==='dragon-desk';
        $('mouth-demo').textContent=entry.kind==='dragon-desk'?'模型未绑定口型':'试试说话嘴型';
        try{localStorage.setItem('lingxi-avatar-v1',id);}catch{}
        window.dispatchEvent(new CustomEvent('lingxi-avatar-changed',{detail:{id:entry.id,characterId:entry.personaId||entry.id,name:entry.name,voicePreset:entry.voicePreset}}));
        await setExpression(window.lingxiCharacter.defaultExpression||'Tsundere');
      }catch(error){
        if(version!==loadVersion)return;
        if(candidate&&candidate!==model)candidate.destroy({children:true,texture:true,baseTexture:true});
        if(model){picker.value=active.id;status.textContent='新角色未能载入，已保留当前角色';}
        else{status.textContent='Live2D 加载失败，暂显示静态预览；请使用最新版 Edge 或 Chrome';canvas.hidden=true;}
        throw error;
      }finally{if(version===loadVersion){stage.classList.remove('is-switching');picker.setAttribute('aria-busy','false');}}
    }
    const response=await fetch('/model-catalog.json');if(!response.ok)throw Error('catalog unavailable');
    catalog=await response.json();if(!Array.isArray(catalog)||!catalog.length)throw Error('empty catalog');
    picker.replaceChildren();for(const item of catalog){const option=document.createElement('option');option.value=item.id;option.textContent=item.name;picker.append(option);}picker.disabled=false;
    picker.onchange=()=>switchModel(picker.value);
    buttons.forEach(b=>b.onclick=()=>setExpression(b.dataset.expression,true));
    window.addEventListener('lingxi-thinking',event=>{thinkingActive=true;drowsyActive=false;caring=/难过|撑不住|好累|很累|生病|害怕|难受|孤独|伤心/.test(event.detail?.text||'');if(caring)$('mood').textContent=window.lingxiCharacter.caring||'我在听，先慢慢说。';if(Date.now()>=manualUntil)setExpression(caring?'TsunShy':window.lingxiCharacter.defaultExpression||'Tsundere');});
    window.addEventListener('lingxi-thinking-end',()=>{thinkingActive=false;});
    window.addEventListener('lingxi-reply',event=>{
      thinkingActive=false;drowsyActive=false;
      if(Date.now()<manualUntil)return;
      const text=event.detail?.text||'';
      const mood=String(event.detail?.mood||'').toLowerCase();
      const moodToExpr={happy:'StarryEye',shy:'Blushed',angry:'Angry',hammer:'Angry',caring:'TsunShy',wink:'StarryEye',bubble:'Blushed',surprised:'StarryEye',default:window.lingxiCharacter.defaultExpression||'Tsundere'};
      const catExpression=active?.kind==='cat'?{idle:'Tsundere',happy:'StarryEye',angry:'Angry',sleepy:'TsunShy',affectionate:'Blushed',caring:'Blushed'}[event.detail?.emotion]:null;
      const next=catExpression||(mood&&moodToExpr[mood])||(caring||/休息|喝水|辛苦|慢慢来|陪你|已经很努力/.test(text)?'TsunShy':/害羞|脸红|有眼光|突、|喜欢你/.test(text)?'Blushed':window.lingxiCharacter.defaultExpression||'Tsundere');
      setExpression(next);
      if(mood&&window.lingxiAvatar&&typeof window.lingxiAvatar.pulse==='function'){
        if(mood==='hammer')window.lingxiAvatar.pulse('pokeAngry',{duration:850});
        else if(mood==='bubble'||mood==='wink'||mood==='happy')window.lingxiAvatar.pulse('pat',{duration:800});
        else if(mood==='angry')window.lingxiAvatar.pulse('poke',{duration:750});
        else if(mood==='caring')window.lingxiAvatar.pulse('hug',{duration:900});
      }
      clearTimeout(autoTimer);autoTimer=setTimeout(()=>{if(Date.now()>=manualUntil)setExpression(window.lingxiCharacter.defaultExpression||'Tsundere');},12000);
    });
    $('tease-cat').onclick=()=>{
      const index=teaseCount++%2,profile=window.lingxiCharacter;
      setExpression(profile.teaseExpressions?.[index]||'Blushed',true);
      if(active?.tapMotion)model.motion?.(active.tapMotion,0);
      else if(active?.kind==='cat')model.motion?.('Tap',index);
      status.textContent=profile.tease?.[index]||'谢谢你来和我互动。';
    };
    stage.addEventListener('pointermove',event=>{
      if(window.lingxiHandActive||!following||!model)return;
      if(event.pointerType==='touch'&&event.target&&event.target.closest&&event.target.closest('button,a,input,select,.stage-toolbar,.lx-stage-pill-bar,.lx-desk-clock-card,.lx-focus-card,.lx-desk-actions'))return;
      const r=canvas.getBoundingClientRect();
      if(r.width<=0||r.height<=0)return;
      const nx=Math.max(-1,Math.min(1,((event.clientX-r.left)/r.width-0.5)*2));
      const ny=Math.max(-1,Math.min(1,(0.5-(event.clientY-r.top)/r.height)*2));
      if(event.pointerType==='touch'){
        touchGazeX=nx*0.85;touchGazeY=ny*0.75;touchGazeActive=true;
        clearTimeout(touchGazeTimer);
        touchGazeTimer=setTimeout(()=>{touchGazeActive=false;},900);
      }
      if(active?.kind==='dragon-desk')dragonPointer=Math.max(-.85,Math.min(.85,nx*0.85));
      else model.focus(event.clientX-r.left,event.clientY-r.top);
    },{passive:true});
    stage.addEventListener('pointerleave',()=>{dragonPointer=0;touchGazeActive=false;if(!window.lingxiHandActive)model?.focus(stage.clientWidth/2,stage.clientHeight/2);});
    stage.addEventListener('pointerup',()=>{if(touchGazeActive){clearTimeout(touchGazeTimer);touchGazeTimer=setTimeout(()=>{touchGazeActive=false;},700);}},{passive:true});
    stage.addEventListener('pointercancel',()=>{touchGazeActive=false;clearTimeout(touchGazeTimer);},{passive:true});
    stage.addEventListener('click',event=>{
      if(active?.kind!=='dragon-desk'||event.target.closest('button,input,select,a,.stage-toolbar'))return;
      const rect=canvas.getBoundingClientRect();
      if(rect.width<=0||rect.height<=0||event.clientX<rect.left||event.clientX>rect.right
        ||event.clientY<rect.top||event.clientY>rect.bottom)return;
      const y=(event.clientY-rect.top)/rect.height;
      setExpression(y<.46?'Tsundere':y<.72?'Angry':'Blushed',true);
    });
    // Face gaze tracking: strong directional head/body/eye turn (left / center / right).
    window.lingxiHandFocus=(nx,ny,active)=>{
      window.lingxiHandActive=!!active;
      if(!active){faceTargetX=0;faceTargetY=0;if(model)model.focus(stage.clientWidth/2,stage.clientHeight/2);return;}
      const cx=Math.max(0,Math.min(1,Number(nx)));
      const cy=Math.max(0,Math.min(1,Number(ny)));
      faceTargetX=(cx-0.5)*2; // -1 (left) .. 0 (center) .. +1 (right)
      faceTargetY=(0.5-cy)*2; // +1 (up) .. -1 (down)
      if(model){const r=canvas.getBoundingClientRect();model.focus(cx*r.width,cy*r.height);}
    };
    $('look-toggle').onclick=()=>{following=!following;$('look-toggle').textContent='视线跟随：'+(following?'开':'关');$('look-toggle').setAttribute('aria-pressed',String(following));if(!following){dragonPointer=0;model?.focus(stage.clientWidth/2,stage.clientHeight/2);}};
    $('mouth-demo').onclick=()=>{demoEnd=performance.now()+3500;$('mouth-demo').textContent='正在演示嘴型…';};
    canvas.addEventListener('webglcontextlost',event=>{event.preventDefault();status.textContent='图形环境已中断，请刷新页面';stage.classList.remove('loaded');});
    function resumeStage(){if(document.hidden||(window.lingxiUi&&!['companion','call'].includes(window.lingxiUi.page())))return;if(model&&model.alpha<0.99){fadeAlpha=1;model.alpha=1;}lastBeforeUpdateAt=0;fit();app.ticker.start();}window.addEventListener('lingxi-ui-page',e=>{if(['companion','call'].includes(e.detail.page))resumeStage();else app.ticker.stop();});document.addEventListener('visibilitychange',()=>{if(document.hidden)app.ticker.stop();else resumeStage();});window.addEventListener('lingxi-device-resume',resumeStage);window.addEventListener('pageshow',resumeStage);canvas.addEventListener('webglcontextrestored',()=>{stage.classList.add('loaded');resumeStage();});
    window.lingxiAvatar={switchModel,setExpression,roomAction,pulse:function(type,opts){
      impulse={type:String(type||''),start:performance.now(),duration:(opts&&opts.duration)||900,dir:(opts&&opts.dir)||1};
      drowsyActive=false;
      const id=active?.id||'';
      try{
        if(active?.kind==='dragon-desk'){
          const map={pat:'ahoge',poke:'key',pokeAngry:'key',hug:'tail',shake:'mouse'};
          dragonReaction={action:map[type]||'tail',started:performance.now()};
        }else if(id==='deepseek-chan'){
          if(type==='pat'){model?.motion?.('BubbleGum',0);model?.expression?.('脸红');}
          else if(type==='poke'){model?.motion?.('SelfieQuick',0);model?.expression?.('调皮');}
          else if(type==='pokeAngry'){model?.motion?.('Hammer',0);model?.expression?.('生气');}
          else if(type==='hug'){model?.motion?.('SprayWater',0);model?.expression?.('冒爱心');}
          else if(type==='shake'){model?.expression?.('晕晕');}
        }else if(id==='cyannyan'){
          const exprMap={pat:['Wink','Happy','Heart'],poke:['Surprised','Puzzled'],pokeAngry:['Mad','Angry'],hug:['HeartEye','TsunShy'],shake:['Surprised','Troubled']};
          const list=exprMap[type];
          if(list&&list.length){const pick=list[Math.floor(Math.random()*list.length)];model?.expression?.(pick);}
        }else if(id==='hiyori'){
          if(type==='pat'||type==='hug')model?.motion?.('TapBody',0);
          else if(type==='poke'||type==='pokeAngry')model?.motion?.('Idle',Math.floor(Math.random()*9));
        }else if(id==='haru'){
          model?.motion?.('TapBody',Math.floor(Math.random()*4));
          const fMap={pat:'F01',poke:'F04',pokeAngry:'F03',hug:'F05',shake:'F06'};
          if(fMap[type])model?.expression?.(fMap[type]);
        }else if(active?.kind==='cat'){
          if(type==='pat')model?.motion?.('FlickUp',0);
          else if(type==='poke'||type==='pokeAngry')model?.motion?.('Flick',0);
          else model?.motion?.('Tap',Math.floor(Math.random()*3));
        }
      }catch(e){}
    },setGazeHint:function(x,y){
      if(x===null||x===undefined){gazeHintActive=false;gazeHintX=0;gazeHintY=0;return;}
      gazeHintX=Math.max(-1,Math.min(1,Number(x)||0));
      gazeHintY=Math.max(-1,Math.min(1,Number(y)||0));
      gazeHintActive=true;
    },clearGazeHint:function(){gazeHintActive=false;gazeHintX=0;gazeHintY=0;},setDrowsy:function(on){drowsyActive=!!on;},setThinking:function(on){thinkingActive=!!on;},refit:fit,get activeId(){return active?.id;},get activeModel(){return active;},get instance(){return model;},get metrics(){return {fps:measuredFps,alpha:model?model.alpha:0,loads:loadedCount,mouth:mouth,phase:callPhase,targetFps:app.ticker.maxFPS,gazeHint:gazeHintActive,touchGaze:touchGazeActive};},callMode:function(on){if(on){deskAct=null;deskNap=false;napBlend=0;}inCall=!!on;callLevel=mouth=0;snapFit=true;resumeStage();},callState:function(phase,level){if(phase!==callPhase){callPhase=phase;if(phase==='INTERRUPTED'||phase==='ENDED'){mouth=callLevel=0;}if(inCall&&['THINKING','LISTENING'].includes(phase))setExpression(phase==='THINKING'?'TsunShy':window.lingxiCharacter.defaultExpression||'Tsundere');}if(typeof level==='number'){callLevel=Math.max(0,level);levelAt=performance.now();}}};
    let initial=catalog.some(x=>x.id==='cyannyan')?'cyannyan':catalog[0].id;try{const saved=localStorage.getItem('lingxi-avatar-v1');if(catalog.some(x=>x.id===saved))initial=saved;}catch{}
    await switchModel(initial);$('mood').textContent=window.lingxiCharacter.mood;
  }catch(error){console.error('Live2D preview failed:',error);status.textContent='Live2D 加载失败，暂显示静态预览；请尝试最新版 Edge 或 Chrome';canvas.hidden=true;}
})();
