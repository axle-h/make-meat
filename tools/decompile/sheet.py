import sys; from PIL import Image,ImageDraw
def sheet(ps,out,w,h,cols):
    r=(len(ps)+cols-1)//cols; S=Image.new('RGB',(w*cols,(h+16)*r),'#888'); d=ImageDraw.Draw(S)
    for i,p in enumerate(ps):
        im=Image.open(p).convert('RGBA'); im.thumbnail((w,h)); x,y=i%cols*w,i//cols*(h+16); S.paste(im,(x,y+16),im); d.text((x+4,y+2),p,fill='white')
    S.save(out)
o=sys.argv[1]
sheet([f'guide/guide_{i}.jpg' for i in range(1,5)],o+'/guide.png',480,1000,4)
sheet(['products/'+x for x in('probe.png','AIBBQLife2.png','AIBBQLife-A7.png','AIBBQLife4.png','Q1.png','Q2.png','box_1.png','box_2.png')],o+'/prod.png',400,300,4)
