import {useEffect, useState} from 'react';
import {Alert, AutoComplete, Button, Input, Segmented, Select, Space, Spin} from 'antd';
import {PlayCircleOutlined, ReloadOutlined} from '@ant-design/icons';
import type {Snapshot} from './main';
import {sauthUrl} from './adminApi';

type Options = {identifiers:string[]; passwordRule:string; passwordMaxDays:number;
  emailCode:boolean;captcha:boolean;slider:boolean;resendSeconds:number};
type Challenge = {challengeId:string;captchaImage?:string;sliderImage?:string};
const labels:Record<string,string>={username:'账号',email:'邮箱',phone:'手机号',idCard:'身份证号'};

/** 读取本服务公开的登录要求，绝不把登录密码、证件号或一次性代码拼进调试示例。 */
export function LoginRequest({data,busy,setBusy,setToken,setOutput}:{
  data?:Snapshot;busy:boolean;setBusy:(value:boolean)=>void;
  setToken:(value:string)=>void;setOutput:(value:string)=>void;
}) {
  const url = (name:string) => sauthUrl(name, data?.apiPrefix);
  async function request(path:string,body?:object) {
    const response = await fetch(url(path), {method:body?'POST':'GET',credentials:'omit',cache:'no-store',
      redirect:'error', headers:body?{'Content-Type':'application/json'}:{}, body:body?JSON.stringify(body):undefined});
    return {status:response.status, result:await response.json()};
  }
  const [options,setOptions]=useState<Options>();
  const [challenge,setChallenge]=useState<Challenge>();
  const [error,setError]=useState('');
  const [loading,setLoading]=useState(true);
  const [sequence,setSequence]=useState(0);
  const [mail,setMail]=useState(false);
  const [identifier,setIdentifier]=useState('');
  const [username,setUsername]=useState('');
  const [password,setPassword]=useState('');
  const [replacement,setReplacement]=useState('');
  const [expired,setExpired]=useState(false);
  const [emailCode,setEmailCode]=useState('');
  const [captcha,setCaptcha]=useState('');
  const [slider,setSlider]=useState<number>();
  const [seconds,setSeconds]=useState(0);
  const [notice,setNotice]=useState('');
  const refresh=()=>{setChallenge(undefined);setSlider(undefined);setCaptcha('');setSequence(n=>n+1)};
  useEffect(()=>{
    let cancelled=false;
    async function init() {
      setLoading(true); setError('');
      try {
        const settings:Options=options??(await request('login-options')).result.data;
        if (!settings?.identifiers?.length) throw Error();
        if (!cancelled) setOptions(settings);
        if (settings.captcha||settings.slider) {
          const {result}=await request('challenge');
          if (!result.data?.challengeId) throw Error(result.message);
          if (!cancelled) setChallenge(result.data);
        }
      } catch(e) {
        if (!cancelled) setError(e instanceof Error && e.message ? e.message : '获取登录策略或挑战失败，请检查认证服务。');
      } finally {
        if (!cancelled) setLoading(false);
      }
    }
    void init();
    return ()=>{cancelled=true};
  },[sequence]);
  useEffect(()=>{
    if (!seconds) return;
    const timer=window.setTimeout(()=>setSeconds(n=>n-1),1000);
    return ()=>window.clearTimeout(timer);
  },[seconds]);
  if (!options && loading) return <Spin/>;
  if (!options || error) return <Alert type="warning" title={error} action={<Button onClick={refresh}>重试</Button>}/>;
  const kind=mail?'email':identifier|| (options.identifiers.length===1 ? options.identifiers[0] : undefined);
  const proof={challengeId:challenge?.challengeId,captcha:options.captcha?captcha:undefined,slider};
  const address={username:username.trim(),tenantId:data?.tenantId,identifier:kind};
  const challengeReady=!loading && (!options.captcha||!!captcha.trim()) && (!options.slider||slider!==undefined)
    && (!(options.captcha||options.slider)||!!challenge?.challengeId);
  const example={...address,username:kind==='email'?'user@example.org':kind==='username'?'lin':'<登录标识>',
    password:mail?undefined:'<登录密码>',emailCode:mail?'<邮箱验证码>':undefined,newPassword:expired&&!mail?'<新密码>':undefined,
    challengeId:options.captcha||options.slider?'<challengeId>':undefined,captcha:options.captcha?'<图形验证码>':undefined,
    slider:options.slider?'<位置百分比>':undefined};
  const clear=()=>{
    setUsername('');setPassword('');setEmailCode('');setReplacement('');setExpired(false);
    setToken('');setOutput('');setNotice('');refresh();
  };
  async function submit(sendCode:boolean) {
    setBusy(true);setNotice('');setToken('');setOutput('');
    try {
      const {status,result}=await request(sendCode?'email-code':'login', {...address,...proof,
        ...(sendCode?{}:mail?{emailCode}:{password,newPassword:expired?replacement:undefined})});
      if (sendCode && String(result.code)==='0') {
        setSeconds(options!.resendSeconds);
        setNotice(options!.captcha || options!.slider ? '已申请验证码。请查收邮件并完成新的验证挑战。' : '已申请验证码，请查收邮件。');
      }
      if (result.code==='password_expired') {
        setExpired(true);setMail(false);
        if (mail && !options!.identifiers.includes('email')) {
          setUsername('');setIdentifier('');
        } else if (mail) setIdentifier('email');
      }
      if (result.data?.token) {
        setToken(result.data.token);setExpired(false);
        result.data.token='•••••• 已自动填入调试令牌';
      }
      setOutput((sendCode?'POST '+url('email-code').pathname+'\n':'')+'HTTP '+status+'\n'+JSON.stringify(result,null,2));
    } catch {
      setOutput('请求失败，请检查当前应用的认证服务。');
    } finally {
      setBusy(false);setPassword('');setEmailCode('');setReplacement('');refresh();
    }
  }
  return <Space orientation="vertical" className="full login-probe">
    {options.emailCode && <Segmented block disabled={busy} value={mail?'mail':'password'}
      options={[{label:'密码登录',value:'password'},{label:'邮箱验证码',value:'mail'}]}
      onChange={value=>{clear();setMail(value==='mail')}}/>}
    {!mail && options.identifiers.length>1 && <Select aria-label="登录标识类型" value={identifier} disabled={busy}
      options={[{value:'',label:'自动识别 · '+options.identifiers.map(k=>labels[k]).join(' / ')},
        ...options.identifiers.map(value=>({value,label:labels[value]}))]}
      onChange={value=>{setIdentifier(value);clear()}}/>}
    <AutoComplete value={username} disabled={busy} onChange={setUsername} allowClear
      placeholder={kind?'输入'+labels[kind]:'输入登录标识或选择账号'}
      options={!kind||kind==='username'?data?.members.filter(m=>Number(m.active)).map(m=>({
        label:m.usernameCn+' · '+m.username,value:m.username})):[]}
      showSearch={{filterOption:(value,option)=>String(option?.label).toLowerCase().includes(value.toLowerCase())}}>
      <Input autoComplete="off" maxLength={254}/>
    </AutoComplete>
    {!mail && <Input.Password disabled={busy} value={password} onChange={e=>setPassword(e.target.value)}
      autoComplete="new-password" placeholder={expired?'原密码':'业务账号密码'}/>}
    {!mail && expired && <><Alert type="warning" title={'密码已到期。新密码要求 '+options.passwordRule}/>
      <Input.Password value={replacement} onChange={e=>setReplacement(e.target.value)} maxLength={128}
        autoComplete="new-password" placeholder="设置新密码"/></>}
    {options.captcha && <Space.Compact block>
      <Input disabled={busy} placeholder="图形验证码" value={captcha} maxLength={5} onChange={e=>setCaptcha(e.target.value)}/>
      {challenge?.captchaImage && <img src={challenge.captchaImage} alt="图形验证码" height="38"/>}
    </Space.Compact>}
    {options.slider && <label className="probe-slider">拖动滑块对准紫色标记中心
      {challenge?.sliderImage && <img src={challenge.sliderImage} alt="滑块目标" width="300"/>}
      <input type="range" aria-label="滑块位置" min={0} max={100} value={slider??0}
        disabled={!challenge||busy} onChange={e=>setSlider(Number(e.target.value))}/>
    </label>}
    {(options.captcha||options.slider) && <Button icon={<ReloadOutlined/>} size="small" disabled={busy||loading} onClick={refresh}>刷新挑战</Button>}
    {mail&&<><small>POST {url('email-code').pathname}</small><Space.Compact block>
      <Input autoComplete="off" value={emailCode} placeholder="邮箱验证码" maxLength={6} onChange={e=>setEmailCode(e.target.value)}/>
      <Button disabled={!challengeReady||!username.trim()||busy||!!seconds} onClick={()=>submit(true)}>
        {seconds?seconds+' 秒后重发':'发送验证码'}</Button>
    </Space.Compact></>}
    {notice&&<Alert type="info" title={notice}/>}
    <small>新密码要求 {options.passwordRule}{options.passwordMaxDays>0?'，有效期 '+options.passwordMaxDays+' 天':''}</small>
    <pre className="json-view">{JSON.stringify(example,null,2)}</pre>
    <Space wrap>
      <Button icon={<PlayCircleOutlined/>} type="primary" loading={busy}
        disabled={!challengeReady||!username.trim()||(mail?!emailCode:!password||expired&&!replacement)}
        onClick={()=>submit(false)}>发送请求</Button>
      <Button disabled={busy} onClick={clear}>清空凭据</Button>
    </Space>
    <small>登录会创建真实会话。凭据仅在当前调试页内存中使用。</small>
  </Space>;
}
