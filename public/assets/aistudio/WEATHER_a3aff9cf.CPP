/*

WEATHER.CPP - Maintain status of current weather conditions

Revision History:

03/25/97	MR	Initial version
10/24/97	FD	Moved from Indy
11/04/99	AB	Moved light code to ENVLIGHT.CPP/H
02/04/00	MR	Separate weather and time of day

*/

#include <stdio.h>
#include <stdlib.h>
#include <math.h>
#include <string.h>
#include <ctype.h>

#include "global.h"
#include "main.h"
#include "weather.h"
#include "ground.h"
#include "matrix.h"
#include "64bit.h"
#include "engine.h"
#include "2d.h"
#include "view.h"
#include "level.h"
#include "displist.h"
#include "cockpit.h"
#include "NewMsg.h"
#include "keys.h"
#include "demo.h"
#include "netgame.h"
#include "mini3d.h"
#include "race.h"
#include "font.h"
#include "box.h"
#include "box3d.h"
#include "hicolor.h"
#include "soundsys.h"	// following needed for sounds
#include "oldgnd.h"

/////////////////////////////////////////////////////////////////////////////
//
// Externals
//
/////////////////////////////////////////////////////////////////////////////

extern int	m1, m2, m3, m4, m5, m6, m7, m8, m9;

extern int	bitsPerPixel;
extern vertexStruct	vertexList[];

extern float	gregAtan2(float x, float y);

extern int	virtualViewHeading;

extern int	screenAspectRatio;
extern int	zoom;

extern int	gLensFlareFlag;

extern int	gameTime;

extern int	groundMirrorFlag;

/////////////////////////////////////////////////////////////////////////////
//
// Data
//
/////////////////////////////////////////////////////////////////////////////

static CWeather	gameWeather;
CWeather *gWeather = &gameWeather;

static int boltTimer;
static int flashTimer;

static int	fogR,fogG,fogB;

#define	MAX_PRECIP	200

#define	MAX_RAIN_HEIGHT	100.0F

struct SPrecip {
	CVector	pos;
	float	h;
	int	splatFlag;
};

static SPrecip	rainList[MAX_PRECIP];

static textureStruct rainTexture = { MRGL_TEXTURE,0,"RAINDRP1.RAW" };
static textureStruct splatTexture = { MRGL_TEXTURE,0,"RAINSPLT.RAW" };
static textureStruct waterSplatTexture = { MRGL_TEXTURE,0,"RAINSPL2.RAW" };
static textureStruct snowTexture = { MRGL_TEXTURE,0,"SNOWFLKE.RAW" };
//static textureStruct glareTexture = { MRGL_TEXTURE,0,"GLARE.RAW" };
static textureStruct glareTexture = { MRGL_TEXTURE,0,"BBWHITE.RAW" };

const float	rainDelta = 200.0;

static SD3DLVertex	*vList = 0;

const int	maxVertexCount = MAX_PRECIP * 4;
const int	maxFaceCount = MAX_PRECIP * 2;

static unsigned short	pList[maxFaceCount * 3];

static int	vertexCount;
static int	faceCount;

//struct SLensFlareLayer {
//	textureStruct	tex;
//	float	axisPosition;
//	float	radius;
//	float	texX1, texY1, texX2, texY2;
//};
//
//const int LENS_FLARE_LAYER_COUNT = 9;
//
//static SLensFlareLayer lensFlareLayerList[LENS_FLARE_LAYER_COUNT] = {
//	{ { MRGL_TEXTURE, 0, "SUN06.RAW"   },  0.200,  43.0 / 916.0,   8.0 / 256.0,   8.0 / 256.0, 248.0 / 256.0, 248.0 / 256.0 },
//	{ { MRGL_TEXTURE, 0, "SUN07.RAW"   }, -0.271,  11.0 / 916.0,   8.0 / 256.0,   8.0 / 256.0, 248.0 / 256.0, 248.0 / 256.0 },
//	{ { MRGL_TEXTURE, 0, "SUN09.RAW"   }, -0.416,  80.0 / 916.0,   8.0 / 256.0,   8.0 / 256.0, 248.0 / 256.0, 248.0 / 256.0 },
//	{ { MRGL_TEXTURE, 0, "SUNCRAM.RAW" }, -0.447, 143.0 / 916.0, 130.0 / 256.0, 130.0 / 256.0, 254.0 / 256.0, 254.0 / 256.0 },
//	{ { MRGL_TEXTURE, 0, "SUN11.RAW"   }, -0.475,  41.0 / 916.0,   8.0 / 256.0,   8.0 / 256.0, 248.0 / 256.0, 248.0 / 256.0 },
//	{ { MRGL_TEXTURE, 0, "SUN12.RAW"   }, -0.643,  61.0 / 916.0,   8.0 / 256.0,   8.0 / 256.0, 248.0 / 256.0, 248.0 / 256.0 },
//	{ { MRGL_TEXTURE, 0, "SUN13.RAW"   }, -0.674,  60.0 / 916.0,   8.0 / 256.0,   8.0 / 256.0, 248.0 / 256.0, 248.0 / 256.0 },
//	{ { MRGL_TEXTURE, 0, "SUNCRAM.RAW" }, -1.000, 213.0 / 916.0, 130.0 / 256.0,   2.0 / 256.0, 254.0 / 256.0, 126.0 / 256.0 },
//	{ { MRGL_TEXTURE, 0, "SUNCRAM.RAW" }, -1.333, 410.0 / 916.0,   2.0 / 256.0, 130.0 / 256.0, 126.0 / 256.0, 254.0 / 256.0 },
//};

static unsigned int	randomColorTable[100];

/////////////////////////////////////////////////////////////////////////////
//
// local prototypes
//
/////////////////////////////////////////////////////////////////////////////

static void initSun();
static void drawSun3d(float obscured);

static float fRand(float min, float max) {

	return min + (rand() * (max - min) * (1.0F / (float)RAND_MAX));

}

/////////////////////////////////////////////////////////////////////////////
//
// Global code
//
/////////////////////////////////////////////////////////////////////////////

const char *getWeatherName(weatherType w) {
	
	switch(w) {
		case WEATHER_CLEAR      : return Message("Clear");
		case WEATHER_FOGGY      : return Message("Foggy");
		case WEATHER_DENSE_FOG  : return Message("Dense Fog");
		case WEATHER_RAIN       : return Message("Rain");
		case WEATHER_SNOW       : return Message("Snow");
	}

	GTFO("Hell froze!");
	return(0);
}

const char *getTimeName(todType t) {
	
	switch(t) {
		case TOD_MIDDAY        : return Message("Midday");
		case TOD_DUSK       : return Message("Dusk");
		case TOD_NIGHT      : return Message("Night");
		case TOD_PITCH_BLACK: return Message("Pitch Black");
	}

	GTFO("Hell froze!");
	return(0);
}

/////////////////////////////////////////////////////////////////////////////
//
// class CWeather member functions
//
/////////////////////////////////////////////////////////////////////////////

CWeather::CWeather() {

	// Default to clear weather

	setWeather(WEATHER_CLEAR);

	// Default to daytime

	setTime(TOD_MIDDAY);

}

CWeather::~CWeather() {
}

/*

	CWeather::init - Initialize weather

*/

void	CWeather::init() {

	// Allocate 32-byte alligned vertex array

	vList = (SD3DLVertex*)g3D->alloc32(maxVertexCount);

	// Compute random colors

	int	i;
	for (i = 0; i < 64; i++) {
		float	v = (float)rand() / (float)RAND_MAX;
//		v = (v + 3.0F) / 4.0F;
		v = (v + 0.25F) / 1.25F;
		int	r,g,b;
		r = (int)(223.0F * v);
		g = (int)(212.0F * v);
		b = (int)(146.0F * v);
		randomColorTable[i] = makeRGB32(r,g,b);
	}

}


/*

	CWeather::kill - Free resources

*/

void	CWeather::kill() {

	// Free up memory

	g3D->free32(vList);
	vList = 0;

}


/*

	CWeather::setWeather - Set the type of weather conditions

*/

void	CWeather::setWeather(weatherType w) {

	// Set variable.  We'll get ready later.  Right now pods might
	// not be mounted, so we can't try to dopen any files or we'll GTFO
	// (when we want to STFI)

	weather = w;

	// Dispatch network packet

	if (gNetwork->mode == eNetServer) {
		gNetwork->changedMyOptions();
	}

}


/*

	CWeather::setTime - Set the time of day

*/

void	CWeather::setTime(todType t) {

	// Set variable.  We'll get ready later.  Right now pods might
	// not be mounted, so we can't try to dopen any files or we'll GTFO
	// (when we want to STFI)

	tod = t;

	// Decide if environmental lights would show up

	if (t == TOD_MIDDAY) {

		// Normally, you'd not have your headlights on

		lightsWouldShowUp = 0;

		// But if there's rain or fog, you'll need them

		switch(weather) {
			case WEATHER_RAIN:
			case WEATHER_FOGGY:
			case WEATHER_DENSE_FOG:
				lightsWouldShowUp = 1;
			break;
		}

	} else {

		// Dawn, dusk, night, pitch black - turn on lights

		lightsWouldShowUp = 1;

	}

	// Turn on vertex lighting if night or pitch black only

	if ((t == TOD_NIGHT) || (t == TOD_PITCH_BLACK)) {
		lightsWouldShowUp = 2;
	}

	// Dispatch network packet

	if (gNetwork->mode == eNetServer) {
		gNetwork->changedMyOptions();
	}

}



/*

	CWeather::getReady - cache textures, init raindrops, etc.

*/

void CWeather::getReady() {
	
//	// Init appropriate systems
//
//	switch(weather) {
//		case WEATHER_CLEAR:
//			initSun();
//			break;
//
//		case WEATHER_CLOUDY:
//			initSun();
//			break;
//
//		case WEATHER_RAIN:
//			initRain();
//			break;
//
//		case WEATHER_SNOW:
//			initSnow();
//			break;
//
//		case WEATHER_DUSK:
//		case WEATHER_NIGHT:
//		case WEATHER_PITCH_BLACK:
//		case WEATHER_FOGGY:
//		case WEATHER_DENSE_FOG:
//			break;
//	}
	
	// Reset precipitation

	int	i;
	for (i = 0; i < MAX_PRECIP; i++) {
		SPrecip *p = &rainList[i];
		p->pos.x = 0.0F;
		p->pos.y = (float)MAX_RAIN_HEIGHT * (float)rand() / (float)RAND_MAX;
		p->pos.z = 0.0F;
		p->splatFlag = 0;
		p->h = 0.0F;
	}

	// Cache lens flare, and snow and rain textures

//	for (i = 0; i < LENS_FLARE_LAYER_COUNT; i++) {
//		g3D->texture(&lensFlareLayerList[i].tex);
//	}
	g3D->texture(&rainTexture);
	g3D->texture(&splatTexture);
	g3D->texture(&waterSplatTexture);
	g3D->texture(&snowTexture);
	g3D->texture(&glareTexture);

}


/*

	CWeather::process - Update effects for the weather

*/

void	CWeather::process(float dt) {
	int	i;

	// Bail if not rain or snow

	if ((weather != WEATHER_RAIN) && (weather != WEATHER_SNOW)) return;

	// Make rain or snow fall

	float	fallSpeed;

	fallSpeed = 160.0F * dt;
	if (weather == WEATHER_SNOW) {
		fallSpeed *= 0.5F;
	}

	// Process precipitation

	float	wh = getWaterHeightF();

	SPrecip *p = rainList;
	for (i = 0; i < MAX_PRECIP; i++) {
		CVector	*eye = &gMainView->eyePos;
		if ((i > MAX_PRECIP / 2) && gRace->isSplitScreenMode()) {
			eye = &gPIPView->eyePos;
		}
		p->pos.y -= fallSpeed;
		if (p->pos.y < p->h) {
			if ((weather == WEATHER_RAIN) && (p->splatFlag == 0)) {
				if (p->h == wh) {
					p->splatFlag = 2;
				} else {
					p->splatFlag = 1;
				}
				p->pos.y = p->h;
			} else {
				p->splatFlag = 0;
				p->h = gGround->fgroundHeight(p->pos);
				if (p->h < wh) p->h = wh;
				p->pos.x = eye->x + rainDelta * 2.0F * ((float)rand() / (float)RAND_MAX - 0.5F);
				if (weather == WEATHER_RAIN) {
					p->pos.y = p->h + MAX_RAIN_HEIGHT;
				} else {
					p->pos.y = p->h + MAX_RAIN_HEIGHT * 0.5F;
				}
				p->pos.z = eye->z + rainDelta * 2.0F * ((float)rand() / (float)RAND_MAX - 0.5F);
			}
		}
		p++;
	}

}

/*

	CWeather::setupRender - Called at beginning of render loop to setup
				fog effects

*/

void	CWeather::setupRender() {

	// Decide if haze should be used on the horizon

	CVector viewPos = g3D->getViewPosition();

	switch (weather) {
		case WEATHER_CLEAR :
		case WEATHER_FOGGY :
		case WEATHER_DENSE_FOG :
		case WEATHER_RAIN :
		case WEATHER_SNOW :
			useHazeFlag = 1;
			break;
		default:
			useHazeFlag = (viewPos.y < getWaterHeightF()) && (!gRace->isSplitScreenMode());
			break;
	}

	// Setup fog

	if ((viewPos.y > getWaterHeightF()) || (gRace->isSplitScreenMode())) {
		setFogTable();
	} else {
		fogR = int(float(getWaterR()) * getAmbientLight());
		fogG = int(float(getWaterG()) * getAmbientLight());
		fogB = int(float(getWaterB()) * getAmbientLight());
	}

	setFogDistance();

}


/*

	CWeather::render - Render all effects for the current weather

*/

void	CWeather::render() {
	int	i;

	// Draw lens flare

	if ((weather == WEATHER_CLEAR) && ((tod == TOD_MIDDAY) || (tod == TOD_DUSK))) {
		renderLensFlare();
	}

	// Draw rain or snow

	if ((weather != WEATHER_RAIN) && (weather != WEATHER_SNOW)) return;

	// Set origin to zero

	g3D->setOrigin(vzero);

	// Select appropriate texture

	if (weather == WEATHER_RAIN) {
		g3D->texture(&rainTexture);
	} else {
		g3D->texture(&snowTexture);
	}

	// Setup blend modes

	g3D->setPolyType(POLY_ZBUFFER);
	g3D->enableBlend();

	// Compute a matrix that rotates heading with view

//	CVector	view = g3D->getViewOrientation();
//	view.p = 0.0;
//	view.b = 0.0;
//	CMatrix	m;
//	m.genMatrix(view);

	float	*mat = g3D->getOrthoMatrix();

	float	xsize = 2.0F;
	float	ysize = 2.0F * 2.0F;
	if (weather == WEATHER_RAIN) {
		xsize = 0.2F;
		ysize = 1.6F * 2.0F;
	}

	CVector	p0,p1,p2,p3;

	p0.x = xsize * mat[0] + ysize * mat[1];
	p0.y = xsize * mat[4] + ysize * mat[5];
	p0.z = xsize * mat[8] + ysize * mat[9];

	p1.x = -xsize * mat[0] + ysize * mat[1];
	p1.y = -xsize * mat[4] + ysize * mat[5];
	p1.z = -xsize * mat[8] + ysize * mat[9];

	p2.x = -xsize * mat[0];
	p2.y = -xsize * mat[4];
	p2.z = -xsize * mat[8];

	p3.x = xsize * mat[0];
	p3.y = xsize * mat[4];
	p3.z = xsize * mat[8];

	// Run through drops and add them to vertex list

	SPrecip *p = rainList;
	int	vCount = 0;
	int	pCount = 0;
	float	snowx,snowy;
	unsigned int	c = 255.0F * gWeather->getLightScalar();
	unsigned int	bgra = 0xff000000 | c | (c << 8) | (c << 16);
	for (i = 0; i < MAX_PRECIP; i++,p++) {

		// Don't add splats

		if (p->splatFlag != 0) continue;

		// Compute verticies

		SD3DLVertex *v = &vList[vCount];

		v->x = p->pos.x + p0.x;
		v->y = p->pos.y + p0.y;
		v->z = p->pos.z + p0.z;
		v->reserved = 0;
		v->bgra = bgra;
		v->spec = 0;
		if (weather == WEATHER_RAIN) {
			v->u = 120.0F / 256.0F;
			v->v = 8.0F / 256.0F;
		} else {
			snowx = (float)(i & 3) * (0.25F);
			snowy = (float)((i >> 2) & 3) * 0.25F;
			v->u = snowx + 56.0F / 256.0F;
			v->v = snowy + 8.0F / 256.0F;
		}
		v++;

		v->x = p->pos.x + p1.x;
		v->y = p->pos.y + p1.y;
		v->z = p->pos.z + p1.z;
		v->reserved = 0;
		v->bgra = bgra;
		v->spec = 0;
		if (weather == WEATHER_RAIN) {
			v->u = 8.0F / 256.0F;
			v->v = 8.0F / 256.0F;
		} else {
			v->u = snowx + 8.0F / 256.0F;
			v->v = snowy + 8.0F / 256.0F;
		}
		v++;

		v->x = p->pos.x + p2.x;
		v->y = p->pos.y + p2.y;
		v->z = p->pos.z + p2.z;
		v->reserved = 0;
		v->bgra = bgra;
		v->spec = 0;
		if (weather == WEATHER_RAIN) {
			v->u = 8.0F / 256.0F;
			v->v = 248.0F / 256.0F;
		} else {
			v->u = snowx + 8.0F / 256.0F;
			v->v = snowy + 56.0F / 256.0F;
		}
		v++;

		v->x = p->pos.x + p3.x;
		v->y = p->pos.y + p3.y;
		v->z = p->pos.z + p3.z;
		v->reserved = 0;
		v->bgra = bgra;
		v->spec = 0;
		if (weather == WEATHER_RAIN) {
			v->u = 120.0F / 256.0F;
			v->v = 248.0F / 256.0F;
		} else {
			v->u = snowx + 56.0F / 256.0F;
			v->v = snowy + 56.0F / 256.0F;
		}

		// Make faces 0,2,1,0,3,2

		unsigned short	*f = &pList[pCount];

		f[0] = 0 + vCount;
		f[1] = 2 + vCount;
		f[2] = 1 + vCount;
		f[3] = 0 + vCount;
		f[4] = 3 + vCount;
		f[5] = 2 + vCount;

		// More polys and verticies

		vCount += 4;
		pCount += 6;

	}
	pCount /= 3;

	// Render vertex list

	if ((vCount >= 3) && (pCount >= 1)) {
		g3D->polyList(vList,vCount,pList,pCount);
	}

	// Bail on snow

	if (weather == WEATHER_SNOW) {
		g3D->disableBlend();
		return;
	}

	// Add splats to vertex list

	g3D->texture(&splatTexture);

	p = rainList;
	vCount = 0;
	pCount = 0;
	for (i = 0; i < MAX_PRECIP; i++,p++) {

		// Add ground splats

		if (p->splatFlag != 1) continue;

		// Compute verticies

		SD3DLVertex *v = &vList[vCount];

		v->x = p->pos.x + p0.x * 2.0F;
		v->y = p->pos.y + p0.y;
		v->z = p->pos.z + p0.z * 2.0F;
		v->reserved = 0;
		v->bgra = bgra;
		v->spec = 0;
		v->u = 120.0F / 256.0F;
		v->v = 8.0F / 256.0F;
		v++;

		v->x = p->pos.x + p1.x * 2.0F;
		v->y = p->pos.y + p1.y;
		v->z = p->pos.z + p1.z * 2.0F;
		v->reserved = 0;
		v->bgra = bgra;
		v->spec = 0;
		v->u = 8.0F / 256.0F;
		v->v = 8.0F / 256.0F;
		v++;

		v->x = p->pos.x + p2.x * 2.0F;
		v->y = p->pos.y + p2.y;
		v->z = p->pos.z + p2.z * 2.0F;
		v->reserved = 0;
		v->bgra = bgra;
		v->spec = 0;
		v->u = 8.0F / 256.0F;
		v->v = 248.0F / 256.0F;
		v++;

		v->x = p->pos.x + p3.x * 2.0F;
		v->y = p->pos.y + p3.y;
		v->z = p->pos.z + p3.z * 2.0F;
		v->reserved = 0;
		v->bgra = bgra;
		v->spec = 0;
		v->u = 120.0F / 256.0F;
		v->v = 248.0F / 256.0F;

		// Make faces 0,2,1,0,3,2

		unsigned short	*f = &pList[pCount];

		f[0] = 0 + vCount;
		f[1] = 2 + vCount;
		f[2] = 1 + vCount;
		f[3] = 0 + vCount;
		f[4] = 3 + vCount;
		f[5] = 2 + vCount;

		// More polys and verticies

		vCount += 4;
		pCount += 6;

	}
	pCount /= 3;

	// Render vertex list

	if ((vCount >= 3) && (pCount >= 1)) {
		g3D->texture(&splatTexture);
		g3D->polyList(vList,vCount,pList,pCount);
	}

	// Add splats to vertex list

	p = rainList;
	vCount = 0;
	pCount = 0;
	xsize *= 4;
	for (i = 0; i < MAX_PRECIP; i++,p++) {

		// Add water splats

		if (p->splatFlag != 2) continue;

		// Compute verticies

		SD3DLVertex *v = &vList[vCount];

		v->x = p->pos.x + xsize;
		v->y = p->pos.y + 0.1F;
		v->z = p->pos.z + xsize;
		v->reserved = 0;
		v->bgra = 0xffffffff;
		v->spec = 0;
		v->u = 248.0F / 256.0F;
		v->v = 8.0F / 256.0F;
		v++;

		v->x = p->pos.x - xsize;
		v->y = p->pos.y + 0.1F;
		v->z = p->pos.z + xsize;
		v->reserved = 0;
		v->bgra = 0xffffffff;
		v->spec = 0;
		v->u = 8.0F / 256.0F;
		v->v = 8.0F / 256.0F;
		v++;

		v->x = p->pos.x - xsize;
		v->y = p->pos.y + 0.1F;
		v->z = p->pos.z - xsize;
		v->reserved = 0;
		v->bgra = 0xffffffff;
		v->spec = 0;
		v->u = 8.0F / 256.0F;
		v->v = 248.0F / 256.0F;
		v++;

		v->x = p->pos.x + xsize;
		v->y = p->pos.y + 0.1F;
		v->z = p->pos.z - xsize;
		v->reserved = 0;
		v->bgra = 0xffffffff;
		v->spec = 0;
		v->u = 248.0F / 256.0F;
		v->v = 248.0F / 256.0F;

		// Make faces 0,2,1,0,3,2

		unsigned short	*f = &pList[pCount];

		f[0] = 0 + vCount;
		f[1] = 2 + vCount;
		f[2] = 1 + vCount;
		f[3] = 0 + vCount;
		f[4] = 3 + vCount;
		f[5] = 2 + vCount;

		// More polys and verticies

		vCount += 4;
		pCount += 6;

	}
	pCount /= 3;

	// Render vertex list

	if (vCount > 0) {
		g3D->texture(&waterSplatTexture);
		g3D->polyList(vList,vCount,pList,pCount);
	}

	// Turn off blending

	g3D->disableBlend();

}

/*

	CWeather::setFogDistance - Set the fog distance based on weather

*/

void	CWeather::setFogDistance() {

	// Determine start and saturation points using 0..1.0 scale

	float start, saturate;

	switch(weather) {
		case WEATHER_RAIN :
			start = 0.0F;
			saturate = 0.707F;
			break;
		case WEATHER_FOGGY :
			start = 0.0F;
			saturate = 10.0F / (float)gGround->getVisibility();
			break;
		case WEATHER_DENSE_FOG :
			start = 0.0F;
			saturate = 5.0F / (float)gGround->getVisibility();
			break;
		default :
			start = 0.5F;
			saturate = 0.707F;
			break;
	}

	//!TEST! Force off on high vis on PC

	if (gGround->getVisibility() > 20) {
		if (weather == WEATHER_CLEAR) {
//			saturate = 2.0F;
//			start = 1.5F;
			saturate = 1.2F;
			start = 0.2F;
		}
	}

	// Set fog close under water

	CVector viewPos = g3D->getViewPosition();
	if ((viewPos.y < getWaterHeightF()) && (!gRace->isSplitScreenMode())) {
		start = 0.0F;
		saturate = 0.1F;
	}

	// Scale start and saturation points to ground system

	g3D->setFog(fogR,fogG,fogB,start * gGround->getVisibility() * 32.0F,saturate * gGround->getVisibility() * 32.0F);

	// Enable or disable fog

	if (useHazeFlag) {
		g3D->enableFog();
	} else {
		g3D->disableFog();
	}

}


/*

	CWeather::setFogTable - Set the fog table based on weather

*/

void	CWeather::setFogTable() {
	float	r,g,b;

	switch(weather) {
		case WEATHER_RAIN:
			r = 72.0F;
			g = 72.0F;
			b = 74.0F;
			break;

		case WEATHER_SNOW:
			r = g = b = 192.0F;
			break;

		case WEATHER_FOGGY:
			r = g = b = 140.0F;
			break;

		case WEATHER_DENSE_FOG:
			r = g = b = 139.0F;
			break;

		case WEATHER_CLEAR:
		default:
			r = g = b = 140.0F;
			break;
	}

	float	s;
	if (tod == TOD_MIDDAY) {
		s = getLightScalar();
	} else {
		s = getAmbientLight();
	}

	fogR = (int)(r * s);
	fogG = (int)(g * s);
	fogB = (int)(b * s);

}


/*

	CWeather::getAmbientLight - return ambient lighting scalar due to weather

*/

float	CWeather::getAmbientLight() {
	float	l;

	switch(tod) {
		case TOD_DUSK:
			#ifdef WINCE
			l = 0.25F;
			#else
			l = 0.1F;
			#endif
			break;
		case TOD_NIGHT:
			l = 0.05F;
			break;
		case TOD_PITCH_BLACK:
			l = 1.0F / 255.0F;
			break;
		default:
			l = 0.35F;
//			l = 0.28F;
			break;
	}

	return(l);

}


/*

	CWeather::getLightScalar - Return scaling vector for light vector

*/

float CWeather::getLightScalar() {
	float	l;

	switch(tod) {
		case TOD_DUSK:
			l = 0.5F;
			break;
		case TOD_NIGHT:
			l = 0.25F;
			break;
		case TOD_PITCH_BLACK:
			l = 1.0F / 255.0F;
			break;
		default:
			l = 0.65F;
			break;
	}

	return(l);

}

/*

	CWeather::getLightVector - Return light vector

*/

CVector	CWeather::getLightVector() {
//	CVector	r;
//	r.x = .7071068F;
//	r.y = -.7071068F;
//	r.z = 0.0F;
//	return(r);
	return(lightVector);
}

/*

	CWeather::setLightVector - Set light vector

*/

void	CWeather::setLightVector(CVector *v) {
	lightVector = *v;
#ifndef LEVEL_EDITOR
	//!KLUDGE! Keep realtime light vector to 45 degrees
	lightVector.y = -sqrt(lightVector.x * lightVector.x + lightVector.z * lightVector.z);
	if (lightVector.y == 0) {
		setDefaultLightVector();
	}
#endif
	lightVector.normalize();
}


/*

	CWeather::setDefaultLightVector - Set default light vector

*/

void	CWeather::setDefaultLightVector() {
	lightVector.x = .7071068F;
	lightVector.y = -.7071068F;
	lightVector.z = 0.0F;
}


/*

	CWeather::getLightning - return current lightning amount (0.0 ... 1.0)

*/

float	CWeather::getLightning() {

	// Make sure lightning is possible

	if (weather != WEATHER_RAIN) return 0.0F;
	
	// Compute lightning level based on physically accurate illumination
	// model, or just kludge it based on what looks good.

	float	l = 0.0F;

	if (flashTimer > 0.0F) l += 0.4F + flashTimer / 128.0F;
	if (boltTimer > 0.0F) l += 0.7F;
	if (l > 1.0F) l = 1.0F;

	return(l);

}


/*

	CWeather::getOverlayColor - return a good color for overlays and font on the background

*/

int	CWeather::getOverlayColor() {
	int	c;

	// Default to light color

	c = STATIC_LHT_BLK;

	// Check for darker screen

	if (tod != TOD_MIDDAY) {
		c = STATIC_GRY;
	}

	return(c);

}

/*

	CWeather::getOverlayShadowColor - return a good color for the font shadow

*/

int	CWeather::getOverlayShadowColor() {

//	// For now, shadow always black
//
//	return(STATIC_BLK);

	// No shadowing

	return(fNO_SHADOW);

}


/////////////////////////////////////////////////////////////////////////////
//
// SOUND
//
/////////////////////////////////////////////////////////////////////////////

//// This is a CSoundEngine-like handle to the sounds of the weather
//
static unsigned ambientRain	= 0;
static unsigned thunder		= 0;
static unsigned rainOnTruck = 0;
static unsigned crickets	= 0;

static int rainActive		= 0;
static int cricketsActive	= 0;
static int thunderActive    = 0;
static int initialSound		= 1;

static int thunderTimer		= float(rand() % 50) * 50000.0f;;
static int prevUnderWater	= 0;

const char WAV_RAIN[]        = "rain4.wav";
const char WAV_THUNDER[]     = "thundr9b.wav";
const char WAV_CRICKETS[]	 = "crickets.wav";


/*

	CWeather::processSounds - do any sounds associated with the weather

*/

void	CWeather::processSounds() {
	
	int weAlreadyHaveASound = 0;
	// No sounds in demo mode
	if (demoMode) return;

	// Determine if the eye is under water
	int underWater = (getViewPosition().y < getWaterLevel()); // true or false

	// Raining - play ambient rain sound
	if (weather == WEATHER_RAIN) 
	{
		if (initialSound)
		{
			touchSample(WAV_RAIN);
			#ifndef WINCE
			touchSample(WAV_THUNDER);
			#endif
			initialSound = 0;
		}

		if (!isSfxActive(ambientRain)) //!rainActive) //
		{
			setNextSfxVol(0.25f);
			setNextSfxFreq(1.0f);
			ambientRain = startSfxNonSpatialized(WAV_RAIN);
			rainActive = 1;
		}

		// Random pitch bend
		//int r = rand();
		//float f = 1.0 + ((r * 2.0 / RAND_MAX) - 1.0) * .015;

		// Adjust if under water
		// check if vehicle came out of or went into water
		if ((underWater) && (!prevUnderWater)) // went under water
		{
			setSfxFreq(ambientRain, 0.6f);
		}
		else if ((!underWater) && (prevUnderWater)) // came out of water
		{
			setSfxFreq(ambientRain, 1.0f);
		}
		
		prevUnderWater = underWater;

#ifndef WINCE
		// hacked up version of thunder timer for now; until lightning code is set		
		if ((thunderTimer -= deltaT) < 0) 
		{
			if ((!isSfxActive(thunder)) && (!underWater))
			{
				int r = rand();
				thunder = startSfxNonSpatialized(WAV_THUNDER);
				float adjustment = float(r) / float(RAND_MAX);
				setSfxVol(thunder,  (adjustment + 0.1f) * 0.5f); 
				setSfxFreq(thunder, (adjustment + 1.0f) * 0.5f);

				thunderActive = 1;
			}
			
			thunderTimer = float(rand() % 50) * 50000.0f;
			//((float(r) * 100000.0f)/float(RAND_MAX)) * 1000.0f;
		}
#endif
		weAlreadyHaveASound = 1;
		//return; // only want one sound for weather/tod
 	} else {
		if (rainActive) 
		{
			killSfx(ambientRain);
			rainActive = 0;
			weAlreadyHaveASound = 0;
		}
		if (thunderActive)
		{
			killSfx(thunder);
			thunderActive = 0;
		}
	}

	// Night or Pitch Black - play crickets
	if ((!weAlreadyHaveASound) && (!underWater) && (tod == TOD_NIGHT || tod == TOD_PITCH_BLACK)) {
		
		if (initialSound)
		{
			touchSample(WAV_CRICKETS);
			initialSound = 0;
		}
		
		
		if (!isSfxActive(crickets)) //!cricketsActive) // 
		{
			crickets = startSfxNonSpatialized(WAV_CRICKETS);
			setSfxVol(crickets, 0.25f);
			cricketsActive = 1;
		}

		return; // only want one sound for weather/tod
	} else {
		if (cricketsActive)
		{
		    killSfx(crickets);
			cricketsActive = 0;
		}
	}


	//
	// Rain sounds hitting the roof of the truck
	//

	// First decide if any rain is hitting the roof of the truck
	//int doRoofRain = 0;
	//if (!underWater && weather == WEATHER_RAIN && gMainView->viewmode == VIEW_COCKPIT) {
	//	point p = getViewPosition();
	//@MR 2/23/99 Need new way for under object detection
	//	if (newSkyHeightPoint(&p) >= maxSkyHeight) doRoofRain = 1;
	//}

	// Now either play it or kill it
	//if (doRoofRain) {
	//	if (!isSfxActive(rainOnTruck)) {
	//		rainOnTruck = startSfxNonSpatialized("rainrf8.wav");
	//		setSfxVol(rainOnTruck, .7);
	//	}

		// Random pitch bend
	//	setSfxFreq(rainOnTruck, 1.0 + ((rand() * 2.0 / RAND_MAX) - 1.0) * .015);

	//} else {
	//	killSfx(rainOnTruck);
	//}
}

/*

	CWeather::killSounds - kill all sounds associated with the weather

*/

void CWeather::killSounds() {
	killSfx(ambientRain);
	killSfx(thunder);
	killSfx(crickets);
	rainActive	   = 0;
	thunderActive  = 0;
	cricketsActive = 0;
	initialSound   = 1;
}

///*
//
//	CWeather::renderLensFlare - Draw lens flare
//
//*/
//
//void	CWeather::renderLensFlare() {
//	int	i;
//
//	// Check if lens flare is selected from menu
//
//	if (gLensFlareFlag == 0) return;
//
//	// Don't draw in blimp mode
//
//	if (gView->viewmode == VIEW_BLIMP) return;
//
//	// Get view position
//
//	CVector	vpos =  g3D->getViewPosition();
//	if (vpos.y < getWaterHeightF()) return;
//
//	// Set origin to view position
//
//	g3D->setOrigin(vpos);
//
//	// Trace back sun position
//
//	CVector	p1 = gWeather->getLightVector() * -256.0F;
//
//	//!TEST! Drop down so we can see it
//
//	p1.y *= 0.5F;
//
//	// Find its location on screen
//
//	STVertex v1;
//	g3D->rotatePoint(&p1.x,&v1);
//	if (v1.z < 0.0F) return;
//
//	// Make sure flare is on the screen
//
//	float	flareX = fabs(v1.x / v1.z);
//	float	flareY = fabs(v1.y / v1.z);
//	if (flareX > 1.333F) return;
//	if (flareY > 1.333F) return;
//
//	// Set brightness
//
//	float	bright;
//	if (flareX > flareY) {
//		bright = flareX;
//	} else {
//		bright = flareY;
//	}
//	if (bright > 1.0F) {
//		bright = (1.333F - bright) * 3.0F;
//	} else {
//		bright = 1.0F;
//	}
////	if (tod != TOD_MIDDAY) {
////		bright *= 0.5;
////	}
//	unsigned int	value = (unsigned int)(bright * 255.0F);
//	value = (value << 24) | 0xffffff;
//
//	// Make its depth constant
//
//	const float	flareDepth = 1.1F;
//
//	p1 *= flareDepth / v1.z;
//
//	// Get ortho matrix
//
//	float	*mat = g3D->getOrthoMatrix();
//
//	// Find location of center of screen
//
//	CVector	p2;
//	p2.x = mat[2] * flareDepth; p2.y = mat[6] * flareDepth; p2.z = mat[10] * flareDepth;
//	STVertex v2;
//	g3D->rotatePoint(&p2.x,&v2);
//
//	// Get delta
//
//	CVector	delta = (p1 - p2);
//
//	// Set blend mode
//
//	int	fog = g3D->getFogEnable();
//
//	g3D->disableFog();
//	g3D->setDestBlend(1);
//	g3D->setPolyType(0);
//
//	// Run through each layer
//
//	for (i = 0; i < LENS_FLARE_LAYER_COUNT; i++) {
//
//		// Get shortcut
//
//		SLensFlareLayer *layer = &lensFlareLayerList[i];
//
//		// Compute 3D starting coordinate
//
//		CVector	f;
//		f = p2 + (layer->axisPosition + 0.271F) * delta / (1.333F - 0.271F + 0.05F);
//
//		// Compute radius
//
//		float	radius = layer->radius * flareDepth;
//		float	u1 = layer->texX1;
//		float	v1 = layer->texY1;
//		float	u2 = layer->texX2;
//		float	v2 = layer->texY2;
//
//		// Compute coordinates
//
//		SD3DLVertex *v = vList;
//
//		v->x = f.x + radius * (mat[0] + mat[1]);
//		v->y = f.y + radius * (mat[4] + mat[5]);
//		v->z = f.z + radius * (mat[8] + mat[9]);
//		v->reserved = 0;
//		v->bgra = value;
//		v->spec = 0;
//		v->u = u2;
//		v->v = v1;
//		v++;
//
//		v->x = f.x + radius * (-mat[0] + mat[1]);
//		v->y = f.y + radius * (-mat[4] + mat[5]);
//		v->z = f.z + radius * (-mat[8] + mat[9]);
//		v->reserved = 0;
//		v->bgra = value;
//		v->spec = 0;
//		v->u = u1;
//		v->v = v1;
//		v++;
//
//		v->x = f.x + radius * (-mat[0] - mat[1]);
//		v->y = f.y + radius * (-mat[4] - mat[5]);
//		v->z = f.z + radius * (-mat[8] - mat[9]);
//		v->reserved = 0;
//		v->bgra = value;
//		v->spec = 0;
//		v->u = u1;
//		v->v = v2;
//		v++;
//
//		v->x = f.x + radius * (mat[0] - mat[1]);
//		v->y = f.y + radius * (mat[4] - mat[5]);
//		v->z = f.z + radius * (mat[8] - mat[9]);
//		v->reserved = 0;
//		v->bgra = value;
//		v->spec = 0;
//		v->u = u2;
//		v->v = v2;
//
//		// Submit polygons to be rendererd
//
//		g3D->texture(&layer->tex);
//		g3D->enableBlend();
//		static unsigned short ballList[6] = { 0,2,1,0,3,2 };
//		g3D->setTextureClamp(1,1);
//		g3D->polyList(vList,4,ballList,2);
//		g3D->disableBlend();
//
//	}
//
//	g3D->setDestBlend(0);
//	g3D->setPolyType(POLY_ZBUFFER);
//	g3D->setFogEnable(fog);
//
//}


/*

	CWeather::rayObjectIntersect - Return float parameter of intersection

*/

int	CWeather::rayObjectIntersect(CVector &p1,CVector &p2) {
	int	i;
	for (i = 0; i < gDisplayList->getCount(); i++) {
		CBox *b = gDisplayList->getObject(i)->object;
		CVector	b1,b2;
		b1 = b->dirmatrix.xformI2B(p1 - b->wPos);
		b2 = b->dirmatrix.xformI2B(p2 - b->wPos);
		CBox3D bb;
		bb.min = b->bMin;
		bb.max = b->bMax;
		if (b->boxType == BOX_CRUSH3_TREE) {
			bb.min *= 0.333F;
			bb.max *= 0.333F;
		}
		float t = bb.rayIntersect(b1,b2 - b1);
		if ((t >= 0.0F) && (t <= 1.0F)) {
			return(1);
		}
	}
	return(0);
}



/*

	CWeather::renderLensFlare - Draw lens flare

*/

void	CWeather::renderLensFlare() {
	CVector	p;

	// Make sure lens flare flag is on

	if (gLensFlareFlag == 0) return;

	// Make sure we're not in blimp mode

	if (gView->viewmode == VIEW_BLIMP) return;

	// Get view position and make sure that eye isn't under water

	CVector	vpos =  g3D->getViewPosition();
	if (vpos.y < getWaterHeightF()) return;

	// Set origin to view position

	g3D->setOrigin(g3D->getViewPosition());

	// Get visiblity

	const float	vis = (float)gGround->getVisibility() * 32.0F;

	// Raytrace 9 points from around sun to the eye

	CVector	eye = g3D->getViewPosition();
	CVector	sunCenter = gWeather->getLightVector() * -vis;
	if (tod != TOD_MIDDAY) {
		sunCenter.y *= 0.5F;
	}

	// Set flag to say that sun is currently visible

	int	sunIsVisible = 1;

	// Get ortho matrix

	float	*mat = g3D->getOrthoMatrix();

	// Rotate corner points around sun to see if sun is offscreen

	const float	visRad = 0.05F * vis;
	unsigned char	code = 0xff;

	CVector	sunTest;

	sunTest.x = sunCenter.x + visRad * (mat[0] + mat[1]);
	sunTest.y = sunCenter.y + visRad * (mat[4] + mat[5]);
	sunTest.z = sunCenter.z + visRad * (mat[8] + mat[9]);
	code &= g3D->returnCode(&sunTest.x);

	sunTest.x = sunCenter.x + visRad * (-mat[0] + mat[1]);
	sunTest.y = sunCenter.y + visRad * (-mat[4] + mat[5]);
	sunTest.z = sunCenter.z + visRad * (-mat[8] + mat[9]);
	code &= g3D->returnCode(&sunTest.x);

	sunTest.x = sunCenter.x + visRad * (mat[0] - mat[1]);
	sunTest.y = sunCenter.y + visRad * (mat[4] - mat[5]);
	sunTest.z = sunCenter.z + visRad * (mat[8] - mat[9]);
	code &= g3D->returnCode(&sunTest.x);

	sunTest.x = sunCenter.x + visRad * (-mat[0] - mat[1]);
	sunTest.y = sunCenter.y + visRad * (-mat[4] - mat[5]);
	sunTest.z = sunCenter.z + visRad * (-mat[8] - mat[9]);
	code &= g3D->returnCode(&sunTest.x);

	if (code != 0) {
		sunIsVisible = 0;
	}

	if (sunIsVisible) {
		int	i;
		CVector	sun1 = sunCenter + eye;
//		for (i = 0; i < gDisplayList->getCount(); i++) {
//			CBox *b = gDisplayList->getObject(i)->object;
//			CVector	b1,b2;
//			b1 = b->dirmatrix.xformI2B(sun1 - b->wPos);
//			b2 = b->dirmatrix.xformI2B(eye - b->wPos);
//			CBox3D bb;
//			bb.min = b->bMin;
//			bb.max = b->bMax;
//			if (b->boxType == BOX_CRUSH3_TREE) {
//				bb.min *= 0.333F;
//				bb.max *= 0.333F;
//			}
//			float t = bb.rayIntersect(b1,b2 - b1);
//			if ((t >= 0.0F) && (t <= 1.0F)) {
//				sunIsVisible = 0;
//				break;
//			}
//		}
		sunIsVisible = !rayObjectIntersect(sun1,eye);
		if (sunIsVisible) {
			if (gGround->rayWorldIntersection(&eye,&sun1) != 0) {
				sunIsVisible = 0;
			}
		}
	}
	static float	visPercent = 0.0F;
	const float	sunSpeed = 4.0F;
	float	dt = (float)::deltaT / 65536.0F * sunSpeed;
	if (sunIsVisible == 0) {
		visPercent -= dt;
		if (visPercent < 0.0F) {
			visPercent = 0.0F;
			return;
		}
	} else {
		visPercent += dt;
		if (visPercent > 1.0F) {
			visPercent = 1.0F;
		}
	}

	// Set opacity

	unsigned int	clr = (unsigned int)(32.0F * visPercent);
	clr = clr << 24;

	// Trace back sun position

	p = gWeather->getLightVector() * -2.0F;

	//!TEST! Drop down so we can see it

	if (tod != TOD_MIDDAY) {
		p.y *= 0.5F;
	}

	// Setup constants

	const float	radius = 200.0F / 256.0F * 2.0F;
	const float	u1 = 0.0F;
	const float	v1 = 0.0F;
	const float	u2 = 1.0F;
	const float	v2 = 1.0F;

	// Compute verticies

	SD3DLVertex *v = vList;

	const int	ringCount = 64;

	int	i;
	for (i = 0; i < ringCount; i++) {
		v->x = p.x;
		v->y = p.y;
		v->z = p.z;
		v->reserved = 0;
		v->bgra = randomColorTable[i] | clr;
		v->spec = 0;
		v->u = 0.5F;
		v->v = 0.5F;
		v++;

		float	a = (float)i / (float)ringCount * pi * 2.0F;
		float	s,c;
		sinCos(&s,&c,a);
		v->x = p.x + radius * mat[0] * s - radius * mat[1] * c;
		v->y = p.y + radius * mat[4] * s - radius * mat[5] * c;
		v->z = p.z + radius * mat[8] * s - radius * mat[9] * c;
		v->reserved = 0;
		v->bgra = randomColorTable[i];// | 0x20000000;
		v->spec = 0;
		v->u = 0.5F;
		v->v = 0.5F;
		v++;

		a = (float)(i + 1) / (float)ringCount * pi * 2.0F;
		sinCos(&s,&c,a);
		v->x = p.x + radius * mat[0] * s - radius * mat[1] * c;
		v->y = p.y + radius * mat[4] * s - radius * mat[5] * c;
		v->z = p.z + radius * mat[8] * s - radius * mat[9] * c;
		v->reserved = 0;
		v->bgra = randomColorTable[i];// | 0x20000000;
		v->spec = 0;
		v->u = 0.5F;
		v->v = 0.5F;
		v++;

	}

	// Create faces

	unsigned short *pl = pList;
	for (i = 0; i < ringCount; i++) {
		pl[2] = i * 3 + 0;
		pl[1] = i * 3 + 1;
		pl[0] = i * 3 + 2;
		pl += 3;
	}

	// Submit polygons to be rendererd

	g3D->enableBlend();
	g3D->setDestBlend(1);
	g3D->setPolyType(0);
	g3D->texture(&glareTexture);
//	g3D->polyList(vList,ringCount * 3,pList,ringCount * 3);
	g3D->polyList(vList,ringCount * 3,pList,ringCount);
	g3D->setDestBlend(0);
	g3D->disableBlend();
	g3D->setPolyType(POLY_ZBUFFER);

}




///////////////////////////////////////////////////////////////////////////////
////
//// LIGHTNING/THUNDER
////
///////////////////////////////////////////////////////////////////////////////
//
//static int nextThunderTimer;
//static point boltVertex[4];
//static int nextBoltTimer;
//static int nextFlashTimer;
//
//static void resetThunderTimer() {
////	nextThunderTimer = (10*256) + (rand() % (30 * 256));
//	nextThunderTimer = 10 * 65536;
//}
//
//static void resetBoltTimer() {
//	nextBoltTimer = rand() % (60 * 256);
//}
//
//static void resetFlashTimer() {
//	nextFlashTimer = rand() % (30 * 256);
//}
//
////---------------------------------------------------------------------------
//// initLightning
//// 
//// reset all timers
//
//static void initLightning() {
//	resetThunderTimer();
//	resetBoltTimer();
//	resetFlashTimer();
//	flashTimer = 0;
//	boltTimer = 0;
//}
//
////---------------------------------------------------------------------------
//// processLightning
//// 
//// update lightning timers, create new flashes, sounds, and bolts
//
//static void processLightning() {
//
////	int dt = deltaT >> 8;
//	int dt = deltaT;
//	nextThunderTimer -= dt;
//
//	if (nextThunderTimer <= 0 && boltTimer <= 0 && flashTimer <= 0) {
//
//		char wav[20];
//		float vol;
//
//		// Time to thunder.  Select rolling thunder or lightning bolt
//		if (rand() % 100 < 50) {
//
//			// Use rolling thunder
//			switch(rand() % 4) {
//				case 0: strcpy(wav, "thundr3b.wav"); break;
//				case 1: strcpy(wav, "thundr5.wav"); break;
//				case 2: strcpy(wav, "thundr6b.wav"); break;
//				case 3: strcpy(wav, "thundr9b.wav"); break;
//			}
//
//			// Force flash now
//			nextFlashTimer = 0;
//			
//			// Random volume
//			vol = fRand(.8, 1.5);
//
//		} else {
//
//			// Bolt of lightning
//			sprintf(wav, "light%d.wav", (rand() % 7) + 1);
//
//			// Random volume
//			vol = fRand(1.0, 1.7);
//
//			// Force lightning bolt now
//			nextBoltTimer = 0;
//			nextFlashTimer = 0;
//
//		}
//
//		// No sounds in demo mode
//		if (!demoMode) {
//// M3			if (!soundEnginePtr->IsValidSfx(thunder)) {
////				thunder = soundEnginePtr->PlaySfx(wav);
////				soundEnginePtr->SetSfxVolume(thunder, vol);
////			}
//		}
//		resetThunderTimer();
//	}
//
//	// Thunder bolt due?
//	if (boltTimer > 0) {
//		boltTimer -= dt;
//	} else {
//		nextBoltTimer -= dt;
//		if (nextBoltTimer <= 0) {
//			// Setup new bolt with random location, but make
//			// it basically in front of you
//			float psi = getViewOrientation().h * (pi/32768.0);
//			psi += fRand(-pi/3, +pi/3);
//			float s = sin(psi);
//			float c = cos(psi);
//			
//			// Locate bottom center of poly (at infinity, on the horizon)
//			point p;
//			p.x = s * 65536*256;
//			p.z = c * 65536*256;
//			p.y = 0;
//
//			// Choose random width and height for poly
//			int w = fRand(80, 120) * 65536;
//			int h = fRand(120, 140) * 65536;
//
//
//			// Choose 4 corner points so bolt always faces us
//			int dx = c * w;
//			int dz = s * -h;
//
//			// Chose random flip
//			if (rand() & 1) {
//				dx = -dx;
//				dz = -dz;
//			}
//
//			// Calc corner points
//			
//			p.x -= dx/2;
//			p.z -= dz/2;
//			boltVertex[0] = p;
//
//			p.y += h;
//			boltVertex[1] = p;
//
//			p.x += dx;
//			p.z += dz;
//			boltVertex[2] = p;
//
//			p.y -= h;
//			boltVertex[3] = p;
//
//			// Set bolt timer to random duration
//			boltTimer = fRand(.1, .3) * 256;
//
//			// Setup a new bolt to strike
//			resetBoltTimer();
//		}
//	}
//
//	// Lightning flash due?
//	if (flashTimer > 0) {
//		flashTimer -= dt;
//	} else {
//		nextFlashTimer -= dt;
//		if (nextFlashTimer <= 0) {
//			
//			// Setup a new flash
//			flashTimer = fRand(.2, .5) * 256;
//
//			// Set another flash to happen after that
//			resetFlashTimer();
//		}
//	}
//
//	// Slam negative timers to 0
//	if (nextBoltTimer < 0) nextBoltTimer = 0;
//	if (nextFlashTimer < 0) nextFlashTimer = 0;
//	if (nextThunderTimer < 0) nextThunderTimer = 0;
//	if (boltTimer < 0) boltTimer = 0;
//	if (flashTimer < 0) flashTimer = 0;
//
//	if (getViewPosition().y < getWaterLevel()) {
//// M3		soundEnginePtr->SetSfxFreqScale(thunder, .6);
//	} else {
//// M3		soundEnginePtr->SetSfxFreqScale(thunder, 1.0);
//	}
//
//}
//
////---------------------------------------------------------------------------
//// drawLightning3d
//// 
//// draw the bolts of lightning
//
//static void drawLightning3d() {
//
//	// Check for bolt of lightning
//	if (boltTimer > 0) {
//
//		// Origin to view position, so it will always be on the horizon
//		point v = getViewPosition();
//		orginStruct	o;
//		o.x3 = v.x;
//		o.y3 = v.y;
//		o.z3 = v.z;
//		orgin(&o);
//		
//		// Rotate pre-computed points
//		rotatePoint(0, &boltVertex[0]);
//		rotatePoint(1, &boltVertex[1]);
//		rotatePoint(2, &boltVertex[2]);
//		rotatePoint(3, &boltVertex[3]);
//		
//		// Fill in MRGL thingy
//		facet4Struct f;
//		f.n = 4;
//		f.a = f.b = f.c = f.d = 0;
//		f.plist[0] = 0;
//		f.plist[1] = 1;
//		f.plist[2] = 2;
//		f.plist[3] = 3;
//
//		static textureStruct tex = { MRGL_TEXTURE,0,"BOLT1.RAW" };
//		texture(&tex);
//
//		const int PAD = 8;
//		vertexList[0].x2s = (  0 + PAD) * 65536; vertexList[0].y2s = (256 - PAD) * 65536;
//		vertexList[1].x2s = (  0 + PAD) * 65536; vertexList[1].y2s = (  0 + PAD) * 65536;
//		vertexList[2].x2s = (256 - PAD) * 65536; vertexList[2].y2s = (  0 + PAD) * 65536;
//		vertexList[3].x2s = (256 - PAD) * 65536; vertexList[3].y2s = (256 - PAD) * 65536;
//
//		if (APImode) {
//			setDestinationBlend(BLEND_ONE);
//			int j = 32768 + boltTimer * 1024;
//			if (j > 65535) j = 65535;
//			vertexList[0].a = j;
//			vertexList[1].a = j;
//			vertexList[2].a = j;
//			vertexList[3].a = j;
//			zratfacet((facetStruct*)&f);
//			setDestinationBlend();
//		} else {
//			xtfacet((facetStruct*)&f);
//		}
//
//	}
//
//}

